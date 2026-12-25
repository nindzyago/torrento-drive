//! The engine against a small swarm on this computer: seeders of different speeds, a film larger than the cache.

use std::{
    net::{Ipv4Addr, SocketAddr},
    num::NonZeroU32,
    path::PathBuf,
    sync::Arc,
    time::{Duration, Instant},
};

use librqbit::{
    AddTorrent, AddTorrentOptions, CreateTorrentOptions, ListenerMode, ListenerOptions, Session, SessionOptions,
    create_torrent, limits::LimitsConfig,
};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::TcpStream,
};
use torrentodrive_engine::Engine;

const MB: usize = 1 << 20;

struct Swarm {
    folder: PathBuf,
    film: Vec<u8>,
    engine: Arc<Engine>,
    hash: String,
    _seeders: Vec<Arc<Session>>,
}

impl Drop for Swarm {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.folder);
    }
}

/// `speeds`: one seeder for each, KB per second.
async fn swarm(film_mb: usize, piece_mb: u32, cache_mb: usize, speeds: &[u32]) -> Swarm {
    let folder = std::env::temp_dir().join(format!("torrento-swarm-{}", rand::random::<u32>()));
    let shared = folder.join("films");
    std::fs::create_dir_all(&shared).unwrap();
    let mut film = vec![0u8; film_mb * MB + 12345];
    rand::fill(&mut film[..]);
    std::fs::write(shared.join("film.mkv"), &film).unwrap();
    let options = CreateTorrentOptions { piece_length: Some(piece_mb * MB as u32), ..Default::default() };
    let torrent = create_torrent(&shared.join("film.mkv"), options, &librqbit::spawn_utils::BlockingSpawner::new(2)).await.unwrap().as_bytes().unwrap();
    let (mut seeders, mut peers) = (vec![], vec![]);
    for speed in speeds {
        let session = Session::new_with_opts(
            shared.clone(),
            SessionOptions {
                dht: None,
                disable_trackers: true,
                disable_local_service_discovery: true,
                listen: Some(ListenerOptions {
                    mode: ListenerMode::TcpOnly,
                    listen_addr: (Ipv4Addr::LOCALHOST, 0).into(),
                    ..Default::default()
                }),
                ratelimits: LimitsConfig { upload_bps: NonZeroU32::new(speed * 1024), download_bps: None },
                ..Default::default()
            },
        )
        .await
        .unwrap();
        let add = AddTorrentOptions { overwrite: true, output_folder: Some(shared.to_string_lossy().into()), ..Default::default() };
        let handle = session.add_torrent(AddTorrent::from_bytes(torrent.clone()), Some(add)).await.unwrap().into_handle().unwrap();
        handle.wait_until_completed().await.unwrap();
        peers.push(SocketAddr::from((Ipv4Addr::LOCALHOST, session.listen_addr().unwrap().port())));
        seeders.push(session);
    }
    let engine = Engine::start_among(folder.join("engine"), (cache_mb * MB) as u64, peers).await.unwrap();
    let hash = engine.add_file(&torrent, "Film").unwrap();
    while engine.status(&hash).unwrap().files.is_empty() {
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    Swarm { folder, film, engine, hash, _seeders: seeders }
}

impl Swarm {
    /// Reads like a player and checks every byte. Returns the time to the first 256 KB and to all of it.
    async fn read(&self, from: usize, len: usize) -> (Duration, Duration) {
        let url = self.engine.url(&self.hash, 1, "film.mkv");
        let (host, path) = url.strip_prefix("http://").unwrap().split_once('/').unwrap();
        let start = Instant::now();
        let mut socket = TcpStream::connect(host).await.unwrap();
        socket.write_all(format!("GET /{path} HTTP/1.1\r\nrange: bytes={from}-\r\n\r\n").as_bytes()).await.unwrap();
        let (mut got, mut first) = (vec![], None);
        let mut head = None;
        while head.is_none_or(|h| got.len() < h + len) {
            let n = tokio::time::timeout(Duration::from_secs(30), socket.read_buf(&mut got)).await.expect("no data for 30 s").unwrap();
            assert!(n > 0, "the stream ended early");
            head = head.or_else(|| got.windows(4).position(|w| w == b"\r\n\r\n").map(|p| p + 4));
            if head.is_some_and(|h| got.len() >= h + 256 * 1024) {
                first.get_or_insert(start.elapsed());
            }
            let s = self.engine.status(&self.hash).unwrap();
            assert!(s.cached <= CACHE_AT_MOST.load(std::sync::atomic::Ordering::Relaxed) as u64, "the cache holds {} MB", s.cached >> 20);
        }
        let head = head.unwrap();
        assert!(got.starts_with(b"HTTP/1.1 206"));
        assert!(got[head..head + len] == self.film[from..from + len], "wrong bytes");
        (first.unwrap(), start.elapsed())
    }
}

static CACHE_AT_MOST: std::sync::atomic::AtomicUsize = std::sync::atomic::AtomicUsize::new(usize::MAX);

/// One seeder is a hundred times slower than the rest, and pieces are as large as in a 4K film: the slow one must
/// not hold the player.
#[tokio::test(flavor = "multi_thread", worker_threads = 6)]
async fn plays_and_seeks_in_a_film_larger_than_the_cache() {
    CACHE_AT_MOST.store(64 * MB + 3 * 8 * MB, std::sync::atomic::Ordering::Relaxed);
    let s = swarm(200, 8, 64, &[4000, 4000, 4000, 4000, 40]).await; // 16 MB/s together
    for (what, from, len) in [("start", 0, 40), ("ahead", 120, 24), ("back", 20, 16), ("the end", 199, 1), ("again from the start", 0, 90)] {
        let (first, all) = s.read(from * MB, len * MB).await;
        println!("{what}: first bytes in {first:.2?}, {:.1} MB/s", len as f64 / all.as_secs_f64());
        assert!(first < Duration::from_secs(4), "{what}: {first:?}");
    }
}
