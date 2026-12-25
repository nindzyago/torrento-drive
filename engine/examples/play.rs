//! Streams a file the way a player does and reports what the user would feel: time to the first bytes, speed, stalls,
//! seeks. `cargo run --release --example play -- <magnet or .torrent file> [seconds] [cache MB]`

use std::time::{Duration, Instant};

use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::TcpStream,
};
use torrentodrive_engine::{Engine, TorrentFile};

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt().with_env_filter(tracing_subscriber::EnvFilter::from_default_env()).init(); // RUST_LOG=debug
    let args: Vec<_> = std::env::args().skip(1).collect();
    let seconds = args.get(1).map_or(20, |s| s.parse().unwrap());
    let cache = args.get(2).map_or(96, |s| s.parse::<u64>().unwrap()) << 20;
    let folder = std::env::temp_dir().join(format!("torrento-play-{}", std::process::id()));
    let engine = Engine::start(folder.clone(), cache).await?;
    let start = Instant::now();
    let hash = match std::fs::read(&args[0]) {
        Ok(torrent) => engine.add_file(&torrent, "check")?,
        Err(_) => engine.add_link(&args[0], "check").await?,
    };
    let files = loop {
        let status = engine.status(&hash)?;
        if let Some(e) = status.error {
            anyhow::bail!(e);
        }
        if !status.files.is_empty() {
            break status.files;
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
    };
    println!("file list in {:.1?}, {} files", start.elapsed(), files.len());
    let file = files.iter().max_by_key(|f| f.len).unwrap();
    println!("{} ({} MB)", file.path, file.len >> 20);

    let begin = Instant::now();
    engine.preload(&hash, file.id).await?;
    loop {
        let s = engine.status(&hash)?;
        if s.preloaded >= s.preload_size || begin.elapsed() > Duration::from_secs(60) {
            println!("preload {} of {} MB in {:.1?}, {} peers, {} seeders", s.preloaded >> 20, s.preload_size >> 20, begin.elapsed(), s.peers, s.seeders);
            break;
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
    let url = engine.url(&hash, file.id, "film.mkv");
    for place in [0, 50, 20, 21] {
        read(&engine, &hash, &url, file, file.len / 100 * place, Duration::from_secs(seconds)).await?;
    }
    std::fs::remove_dir_all(folder)?;
    Ok(())
}

async fn read(engine: &Engine, hash: &str, url: &str, file: &TorrentFile, from: u64, time: Duration) -> anyhow::Result<()> {
    let rest = url.strip_prefix("http://").unwrap();
    let (host, path) = rest.split_once('/').unwrap();
    let start = Instant::now();
    let mut socket = TcpStream::connect(host).await?;
    socket.write_all(format!("GET /{path} HTTP/1.1\r\nRange: bytes={from}-\r\n\r\n").as_bytes()).await?;
    let (mut buf, mut total, mut first, mut stall, mut last) = (vec![0; 256 << 10], 0u64, None, Duration::ZERO, Instant::now());
    let mut cached = 0;
    while start.elapsed() < time {
        let Ok(n) = tokio::time::timeout(time.saturating_sub(start.elapsed()), socket.read(&mut buf)).await else { break };
        let n = n?;
        if n == 0 {
            break;
        }
        total += n as u64;
        if total > 1 << 20 {
            first.get_or_insert(start.elapsed());
            stall = stall.max(last.elapsed());
        }
        last = Instant::now();
        cached = cached.max(engine.status(hash)?.cached);
    }
    let s = engine.status(hash)?;
    println!(
        "from {:>3}%: first MB in {:?}, {:.1} MB/s, longest wait {:.1?}, {} peers, cache up to {} MB",
        from * 100 / file.len, first, total as f64 / start.elapsed().as_secs_f64() / 1e6, stall, s.peers, cached >> 20
    );
    Ok(())
}
