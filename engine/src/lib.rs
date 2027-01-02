//! Torrento Drive's torrent engine. It finds peers, downloads the part of a film the player is at and hands it over by
//! loopback HTTP, all inside the app's own process. Films stay in a memory cache of limited size, never on disk.

mod cache;
mod http;
mod library;
mod web_peer;

#[cfg(target_os = "android")]
mod android;

use std::{
    collections::HashMap,
    net::{Ipv4Addr, Ipv6Addr, SocketAddr},
    path::PathBuf,
    sync::{
        Arc, Mutex, MutexGuard,
        atomic::{AtomicU64, AtomicUsize, Ordering},
    },
    time::{Duration, Instant},
};

use anyhow::{Context, bail};
use cache::{Cache, CacheFactory};
use library::Library;
use librqbit::{
    AddTorrent, AddTorrentOptions, DhtSessionConfig, FileStream, ListenerMode, ListenerOptions, Magnet, ManagedTorrent, ManagedTorrentState,
    STREAMS_LOOKAHEAD, Session, SessionOptions, dht::DhtPersistenceConfig, storage::StorageFactoryExt,
    torrent_from_bytes,
};
use serde::Serialize;
use tokio::{io::AsyncReadExt, net::TcpListener, sync::OnceCell, task::AbortHandle};
use web_peer::{WebFile, WebPeer, WebTorrent};

const MB: u64 = 1024 * 1024;
/// A magnet link has to find someone who sends the file list; rare torrents take minutes.
const METADATA_WAIT: Duration = Duration::from_secs(180);
/// A torrent nobody reads from is let go after this long, with its memory and connections.
const IDLE: Duration = Duration::from_secs(5 * 60);
/// How long a file keeps downloading ahead after the player hung up: it comes back at once after a seek, or in a
/// couple of minutes for an episode that was buffered before the previous one ended.
const PARKED: Duration = Duration::from_secs(3 * 60);
/// Peers connected at a time, per torrent.
const PEERS: usize = 60;
/// Asked about every public torrent besides its own trackers.
const TRACKERS: [&str; 6] = [
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.stealth.si:80/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://exodus.desync.com:6969/announce",
    "udp://explodie.org:6969/announce",
    "udp://opentor.org:2710/announce",
];

pub struct Engine {
    session: Arc<Session>,
    http: reqwest::Client,
    web: Arc<WebPeer>,
    library: Library,
    port: u16,
    token: String,
    cache_limit: u64,
    torrents: Mutex<HashMap<String, Arc<Entry>>>,
    /// Only in tests: the whole swarm.
    peers: Vec<SocketAddr>,
}

/// A torrent asked for in this run: being opened, open, or failed.
struct Entry {
    title: String,
    /// What it was added with, unless the library already has its .torrent.
    magnet: Option<String>,
    open: OnceCell<Arc<Torrent>>,
    error: Mutex<Option<String>>,
    used: Mutex<Instant>,
}

struct Torrent {
    handle: Arc<ManagedTorrent>,
    cache: Arc<Cache>,
    /// In the order shown to the user; a file's id is its place here, counted from 1 as TorrServer did, so watch
    /// history from the versions with TorrServer still points at the right episodes.
    files: Vec<TorrentFile>,
    /// Connections of players right now.
    readers: AtomicUsize,
    parked: Mutex<HashMap<usize, (FileStream, Instant)>>,
    preload: Mutex<Option<Preload>>,
    trim: AbortHandle,
}

struct Preload {
    file: usize,
    have: Arc<AtomicU64>,
    size: u64,
    tasks: Vec<AbortHandle>,
}

#[derive(Serialize, Clone)]
pub struct TorrentFile {
    pub id: usize,
    pub path: String,
    pub len: u64,
    /// Index in the torrent itself.
    #[serde(skip)]
    index: usize,
}

#[derive(Serialize, Default)]
pub struct Status {
    /// Empty until the file list is known.
    pub files: Vec<TorrentFile>,
    pub seeders: usize,
    pub peers: usize,
    /// Everyone heard of, connected or not.
    pub seen: usize,
    /// Bytes per second.
    pub speed: u64,
    pub preloaded: u64,
    pub preload_size: u64,
    /// Memory the film takes now.
    pub cached: u64,
    pub error: Option<String>,
}

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

impl Drop for Preload {
    fn drop(&mut self) {
        self.tasks.iter().for_each(AbortHandle::abort);
    }
}

impl Drop for Torrent {
    fn drop(&mut self) {
        self.trim.abort();
    }
}

impl Engine {
    /// `cache_limit`: bytes of memory for films.
    pub async fn start(folder: PathBuf, cache_limit: u64) -> anyhow::Result<Arc<Self>> {
        Self::start_among(folder, cache_limit, vec![]).await
    }

    /// For tests: with `peers` given, talks only to them and to nobody else.
    #[doc(hidden)]
    pub async fn start_among(folder: PathBuf, cache_limit: u64, peers: Vec<SocketAddr>) -> anyhow::Result<Arc<Self>> {
        let public = peers.is_empty();
        std::fs::create_dir_all(&folder)?;
        // what is ahead of the player; the rest holds what was just watched, for short steps back
        STREAMS_LOOKAHEAD.store(cache_limit / 10 * 6, Ordering::Relaxed);
        // some networks and boxes have no IPv6, and a network that blocks UDP leaves no DHT: trackers still work
        let options = |dht: bool, ipv4_only: bool| SessionOptions {
            disable_trackers: !public,
            dht: (dht && public).then(|| DhtSessionConfig {
                persistence: Some(DhtPersistenceConfig { config_filename: Some(folder.join("dht.json")), ..Default::default() }),
                ..Default::default()
            }),
            disable_local_service_discovery: ipv4_only || !public,
            ipv4_only,
            // peers behind a router of their own can only come to us
            listen: public.then(|| ListenerOptions {
                mode: ListenerMode::TcpAndUtp,
                listen_addr: if ipv4_only { (Ipv4Addr::UNSPECIFIED, 0).into() } else { (Ipv6Addr::UNSPECIFIED, 0).into() },
                enable_upnp_port_forwarding: true,
                ipv4_only,
                ..Default::default()
            }),
            peer_limit: Some(PEERS),
            trackers: TRACKERS.iter().filter_map(|t| t.parse().ok()).collect(),
            ..Default::default()
        };
        let films = folder.join("films"); // nothing is written there, librqbit only wants a name
        let mut session = Session::new_with_opts(films.clone(), options(true, false)).await;
        for dht in [true, false] {
            if let Err(e) = &session {
                tracing::warn!("torrent session: {e:#}");
                session = Session::new_with_opts(films.clone(), options(dht, true)).await;
            }
        }
        let session = session.context("can't start the torrent session")?;
        let listener = TcpListener::bind(("127.0.0.1", 0)).await?;
        let http = http_client()?;
        let engine = Arc::new(Self {
            session,
            web: WebPeer::start(http.clone()).await?,
            http,
            library: Library::load(folder.join("torrents"))?,
            port: listener.local_addr()?.port(),
            token: hex::encode(rand::random::<[u8; 16]>()),
            cache_limit,
            torrents: Default::default(),
            peers,
        });
        tokio::spawn(http::serve(listener, engine.clone()));
        let sweeper = Arc::downgrade(&engine);
        tokio::spawn(async move {
            loop {
                tokio::time::sleep(Duration::from_secs(20)).await;
                let Some(engine) = sweeper.upgrade() else { return };
                engine.sweep(None).await;
            }
        });
        Ok(engine)
    }

    fn token(&self) -> &str {
        &self.token
    }

    /// Address of a file for a player. It works before there is any data: reads wait for their pieces.
    pub fn url(&self, hash: &str, id: usize, name: &str) -> String {
        let name: String = url::form_urlencoded::byte_serialize(name.as_bytes()).collect::<String>().replace('+', "%20");
        format!("http://127.0.0.1:{}/{}/{hash}/{id}/{name}", self.port, self.token)
    }

    /// Whether a player is connected to any torrent.
    pub fn busy(&self) -> bool {
        lock(&self.torrents).values().any(|e| e.open.get().is_some_and(|t| t.readers.load(Ordering::Relaxed) > 0))
    }

    /// The torrent opened under this title before, if it can be opened without its tracker.
    pub fn find(self: &Arc<Self>, title: &str) -> Option<String> {
        let hash = self.library.find(title)?;
        self.begin(&hash, title, None);
        Some(hash)
    }

    /// Opens a .torrent file in the background, see [`Engine::status`]. Returns its hash.
    pub fn add_file(self: &Arc<Self>, torrent: &[u8], title: &str) -> anyhow::Result<String> {
        let hash = torrent_from_bytes(torrent).context("this isn't a .torrent file")?.info_hash.as_string();
        self.library.save(&hash, title, torrent)?;
        self.begin(&hash, title, None);
        Ok(hash)
    }

    /// The same for a magnet link or the http address of a .torrent file.
    pub async fn add_link(self: &Arc<Self>, link: &str, title: &str) -> anyhow::Result<String> {
        if link.starts_with("http://") || link.starts_with("https://") {
            let answer = self.http.get(link).timeout(Duration::from_secs(30)).send().await?.error_for_status()?;
            return self.add_file(&answer.bytes().await?, title);
        }
        let hash = Magnet::parse(link)
            .context("neither a magnet link nor an address")?
            .as_id20()
            .context("the magnet link has no BitTorrent v1 hash")?
            .as_string();
        self.begin(&hash, title, Some(link.to_owned()));
        Ok(hash)
    }

    /// Starts opening unless it is open or on the way; a failed one gets another try.
    fn begin(self: &Arc<Self>, hash: &str, title: &str, magnet: Option<String>) {
        let mut torrents = lock(&self.torrents);
        if let Some(entry) = torrents.get(hash)
            && lock(&entry.error).is_none()
        {
            *lock(&entry.used) = Instant::now();
            return;
        }
        let entry = Arc::new(Entry {
            title: title.into(),
            magnet,
            open: OnceCell::new(),
            error: Mutex::new(None),
            used: Mutex::new(Instant::now()),
        });
        torrents.insert(hash.into(), entry);
        let (engine, hash) = (self.clone(), hash.to_owned());
        tokio::spawn(async move {
            if let Err(e) = engine.torrent(&hash).await {
                tracing::warn!("opening {hash}: {e:#}");
            }
        });
    }

    /// The torrent, opened if it isn't yet or has been let go meanwhile.
    async fn torrent(self: &Arc<Self>, hash: &str) -> anyhow::Result<Arc<Torrent>> {
        let entry = lock(&self.torrents).get(hash).cloned();
        let entry = match entry {
            Some(entry) => entry,
            None if self.library.torrent(hash).is_some() => {
                self.begin(hash, "", None);
                lock(&self.torrents).get(hash).cloned().context("the torrent was just closed")?
            }
            None => bail!("the torrent isn't open"),
        };
        *lock(&entry.used) = Instant::now();
        let opened = entry.open.get_or_try_init(|| self.open(hash, &entry)).await;
        *lock(&entry.used) = Instant::now();
        match opened {
            Ok(torrent) => Ok(torrent.clone()),
            Err(e) => {
                *lock(&entry.error) = Some(format!("{e:#}"));
                Err(e)
            }
        }
    }

    async fn open(&self, hash: &str, entry: &Entry) -> anyhow::Result<Arc<Torrent>> {
        let known = self.library.torrent(hash);
        let mut initial_peers = self.peers.clone();
        let (add, wait) = match (&known, &entry.magnet) {
            (Some(bytes), _) => {
                if let Some((hash, web)) = web_torrent(bytes)? {
                    self.web.register(hash, web);
                    initial_peers.push(self.web.addr());
                }
                (AddTorrent::from_bytes(bytes.clone()), Duration::from_secs(30))
            }
            (None, Some(magnet)) => (AddTorrent::from_url(magnet.clone()), METADATA_WAIT),
            (None, None) => bail!("the torrent isn't open"),
        };
        let cache = Cache::new(self.cache_limit);
        let options = AddTorrentOptions {
            // nothing by itself: only what streams ask for
            only_files: Some(vec![]),
            overwrite: true,
            initial_peers: (!initial_peers.is_empty()).then_some(initial_peers),
            storage_factory: Some(CacheFactory(cache.clone()).boxed()),
            ..Default::default()
        };
        let handle = tokio::time::timeout(wait, self.session.add_torrent(add, Some(options)))
            .await
            .context("nobody sent the file list: the torrent may have no live seeders")??
            .into_handle()
            .context("no torrent")?;
        handle.wait_until_initialized().await?;
        let (files, bytes) = handle.with_metadata(|m| {
            let files = m.file_infos.iter().enumerate().filter(|(_, f)| !f.attrs.padding);
            let files = files.map(|(index, f)| (index, f.relative_filename.to_string_lossy().into_owned(), f.len));
            (in_order(files.collect()), m.torrent_bytes.clone())
        })?;
        if known.is_none() {
            self.library.save(hash, &entry.title, &bytes)?;
        }
        let trim = {
            let (cache, handle) = (cache.clone(), handle.clone());
            tokio::spawn(async move {
                loop {
                    cache.full.notified().await;
                    if cache.over_limit() {
                        handle.forget_pieces(cache.oldest_first(), || !cache.over_limit());
                    }
                }
            })
        };
        Ok(Arc::new(Torrent {
            handle,
            cache,
            files,
            readers: AtomicUsize::new(0),
            parked: Default::default(),
            preload: Default::default(),
            trim: trim.abort_handle(),
        }))
    }

    /// Lets go of torrents nobody reads from: all but `keep` at once, or, without it, those idle for long.
    async fn sweep(&self, keep: Option<&str>) {
        let mut gone = vec![];
        lock(&self.torrents).retain(|hash, entry| {
            let Some(torrent) = entry.open.get() else {
                // still opening, or failed: the error stays for a while so the app can show it
                return lock(&entry.error).is_none() || lock(&entry.used).elapsed() < IDLE;
            };
            lock(&torrent.parked).retain(|_, (_, since)| since.elapsed() < PARKED);
            if torrent.readers.load(Ordering::Relaxed) > 0 {
                *lock(&entry.used) = Instant::now();
                return true;
            }
            let stays = match keep {
                Some(keep) => hash == keep,
                None => lock(&entry.used).elapsed() < IDLE,
            };
            if !stays {
                gone.push(torrent.clone());
            }
            stays
        });
        for torrent in gone {
            lock(&torrent.preload).take();
            lock(&torrent.parked).clear();
            if let Err(e) = self.session.delete(torrent.handle.id().into(), false).await {
                tracing::warn!("closing a torrent: {e:#}");
            }
            torrent.cache.clear();
        }
    }

    pub fn status(&self, hash: &str) -> anyhow::Result<Status> {
        let entry = lock(&self.torrents).get(hash).cloned().context("the torrent isn't open")?;
        if let Some(error) = lock(&entry.error).clone() {
            return Ok(Status { error: Some(error), ..Default::default() });
        }
        let Some(torrent) = entry.open.get() else { return Ok(Status::default()) };
        let stats = torrent.handle.stats();
        let live = torrent.handle.with_state(|s| match s {
            ManagedTorrentState::Live(live) => Some(live.clone()),
            _ => None,
        });
        let (peers, seeders) = live.map_or((0, 0), |l| l.live_peers());
        let (preloaded, preload_size) =
            lock(&torrent.preload).as_ref().map_or((0, 0), |p| (p.have.load(Ordering::Relaxed).min(p.size), p.size));
        Ok(Status {
            files: torrent.files.clone(),
            seeders,
            peers,
            seen: stats.live.as_ref().map_or(0, |l| l.snapshot.peer_stats.seen as usize),
            speed: stats.live.as_ref().map_or(0, |l| l.download_speed.as_bytes()),
            preloaded,
            preload_size,
            cached: torrent.cache.bytes(),
            error: stats.error,
        })
    }

    /// Loads the start of a file, and its end, where many containers keep their index.
    /// Progress is in [`Engine::status`].
    pub async fn preload(self: &Arc<Self>, hash: &str, id: usize) -> anyhow::Result<()> {
        let torrent = self.torrent(hash).await?;
        let file = torrent.file(id)?.clone();
        // a small part: the viewer waits for it. The rest of the cache fills while the film plays
        let head = (self.cache_limit / 20 * 3).min(file.len);
        let tail = MB.min(file.len - head);
        let have = Arc::new(AtomicU64::new(0));
        let mut tasks = vec![];
        for (from, len, park) in [(0, head, true), (file.len - tail, tail, false)] {
            let mut stream = torrent.handle.clone().stream(file.index).await?;
            let (have, torrent) = (have.clone(), torrent.clone());
            let task = tokio::spawn(async move {
                let read = async {
                    tokio::io::AsyncSeekExt::seek(&mut stream, std::io::SeekFrom::Start(from)).await?;
                    let mut buf = vec![0; 64 * 1024];
                    let mut left = len;
                    while left > 0 {
                        let want = buf.len().min(left as usize);
                        let n = stream.read(&mut buf[..want]).await?;
                        if n == 0 {
                            break;
                        }
                        have.fetch_add(n as u64, Ordering::Relaxed);
                        left -= n as u64;
                    }
                    tokio::io::AsyncSeekExt::seek(&mut stream, std::io::SeekFrom::Start(0)).await
                };
                match read.await {
                    Ok(_) if park => torrent.park(file.index, stream),
                    Ok(_) => {}
                    Err(e) => {
                        tracing::warn!("preload: {e:#}");
                        have.store(u64::MAX / 2, Ordering::Relaxed); // done waiting: the player will show what is wrong
                    }
                }
            });
            tasks.push(task.abort_handle());
        }
        *lock(&torrent.preload) = Some(Preload { file: file.index, have, size: head + tail, tasks });
        Ok(())
    }

    /// The user went back before the buffer was full.
    pub fn stop_preload(&self, hash: &str) {
        if let Some(torrent) = lock(&self.torrents).get(hash).and_then(|e| e.open.get()) {
            lock(&torrent.preload).take();
        }
    }

    /// A stream for a player's connection.
    async fn read(self: &Arc<Self>, hash: &str, id: usize) -> anyhow::Result<Reader> {
        let torrent = self.torrent(hash).await?;
        let file = torrent.file(id)?.clone();
        torrent.readers.fetch_add(1, Ordering::Relaxed);
        // counts itself out when dropped, also if the next lines fail
        let mut reader = Reader { torrent: torrent.clone(), file, stream: None };
        self.sweep(Some(hash)).await;
        reader.stream = Some(torrent.handle.clone().stream(reader.file.index).await?);
        // the new stream takes over from whatever kept this file going
        lock(&torrent.parked).remove(&reader.file.index);
        let mut preload = lock(&torrent.preload);
        if preload.as_ref().is_some_and(|p| p.file == reader.file.index) {
            preload.take();
        }
        drop(preload);
        Ok(reader)
    }
}

impl Torrent {
    fn file(&self, id: usize) -> anyhow::Result<&TorrentFile> {
        id.checked_sub(1).and_then(|i| self.files.get(i)).context("no such file")
    }

    /// Keeps a stream after its player hung up, so that the file goes on downloading ahead of that place.
    fn park(&self, file: usize, stream: FileStream) {
        lock(&self.parked).insert(file, (stream, Instant::now()));
    }
}

/// A player's connection to a file.
struct Reader {
    torrent: Arc<Torrent>,
    file: TorrentFile,
    stream: Option<FileStream>,
}

impl Reader {
    fn stream(&mut self) -> anyhow::Result<&mut FileStream> {
        self.stream.as_mut().context("the stream is closed")
    }
}

impl Drop for Reader {
    fn drop(&mut self) {
        // another connection to the same file goes on by itself
        if self.torrent.readers.fetch_sub(1, Ordering::Relaxed) == 1
            && let Some(stream) = self.stream.take()
        {
            self.torrent.park(self.file.index, stream);
        }
    }
}

/// Files sorted by path, numbers by value ("2" before "10"), with ids from 1.
fn in_order(mut files: Vec<(usize, String, u64)>) -> Vec<TorrentFile> {
    files.sort_by(|a, b| natural(&a.1, &b.1));
    let numbered = files.into_iter().enumerate();
    numbered.map(|(i, (index, path, len))| TorrentFile { id: i + 1, path, len, index }).collect()
}

/// Compares from the first difference on, or from the start of the number it lies in: numbers by value and before
/// anything else, the rest byte by byte.
fn natural(a: &str, b: &str) -> std::cmp::Ordering {
    let (a, b) = (a.as_bytes(), b.as_bytes());
    let mut at = a.iter().zip(b).take_while(|(x, y)| x == y).count();
    while at > 0 && a[at - 1].is_ascii_digit() {
        at -= 1;
    }
    let number = |s: &[u8]| {
        let digits = s.iter().take_while(|c| c.is_ascii_digit()).count();
        std::str::from_utf8(&s[..digits]).ok()?.parse::<u64>().ok()
    };
    let (a, b) = (&a[at..], &b[at..]);
    match (number(a), number(b)) {
        (Some(x), Some(y)) => x.cmp(&y).then_with(|| a.cmp(b)),
        (Some(_), None) => std::cmp::Ordering::Less,
        (None, Some(_)) => std::cmp::Ordering::Greater,
        (None, None) => a.cmp(b),
    }
}

/// For web seeds and .torrent files. It checks certificates against Mozilla's list instead of asking Android: on
/// Android 9 the check in rustls-platform-verifier calls sites with a Let's Encrypt certificate "revoked", some of
/// Internet Archive's servers and pandacd.io among them, though they aren't.
/// librqbit's own client still uses that check for https trackers; udp trackers, DHT and web seeds don't.
fn http_client() -> anyhow::Result<reqwest::Client> {
    let roots = webpki_root_certs::TLS_SERVER_ROOT_CERTS.iter().map(|c| reqwest::Certificate::from_der(c));
    Ok(reqwest::Client::builder()
        .user_agent("torrento-drive")
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(Duration::from_secs(20))
        .tls_certs_only(roots.collect::<Result<Vec<_>, _>>()?)
        .build()?)
}

/// The web seeds of a .torrent file, if it has any this engine can use.
fn web_torrent(bytes: &[u8]) -> anyhow::Result<Option<([u8; 20], WebTorrent)>> {
    let meta = torrent_from_bytes(bytes).context("this isn't a .torrent file")?;
    let seeds = url_list(bytes);
    if seeds.is_empty() {
        return Ok(None);
    }
    let hash = meta.info_hash.0;
    let info = meta.info.data.validate()?;
    let files = info
        .iter_file_details()
        .map(|f| WebFile { path: f.filename.to_vec(), len: f.len })
        .collect();
    let info = info.info();
    let name = info.name.as_ref().map(|n| String::from_utf8_lossy(n.as_ref()).into_owned()).unwrap_or_default();
    let torrent = WebTorrent { name, multi_file: info.files.is_some(), seeds, piece_len: info.piece_length as u64, files };
    Ok(Some((hash, torrent)))
}

/// `url-list` (BEP 19): one address or a list of them. HTTPS first; relative entries are skipped.
fn url_list(bytes: &[u8]) -> Vec<url::Url> {
    let Some(at) = bytes.windows(10).position(|w| w == b"8:url-list") else { return vec![] };
    let mut rest = &bytes[at + 10..];
    let list = rest.first() == Some(&b'l');
    if list {
        rest = &rest[1..];
    }
    let mut out = vec![];
    while rest.first().is_some_and(u8::is_ascii_digit) {
        let Some(colon) = rest.iter().position(|b| *b == b':') else { break };
        let Some(len) = std::str::from_utf8(&rest[..colon]).ok().and_then(|n| n.parse::<usize>().ok()) else { break };
        let Some(text) = rest.get(colon + 1..colon + 1 + len) else { break };
        if let Some(url) = std::str::from_utf8(text).ok().and_then(|t| url::Url::parse(t).ok())
            && matches!(url.scheme(), "http" | "https")
        {
            out.push(url);
        }
        rest = &rest[colon + 1 + len..];
        if !list {
            break;
        }
    }
    out.sort_by_key(|u| u.scheme() != "https");
    out
}

#[cfg(test)]
mod tests {
    use super::{in_order, url_list};

    #[test]
    fn files_in_the_order_of_their_numbers() {
        let paths = ["S/e10.mkv", "S/e2.mkv", "S/e1.mkv", "S/extra.mkv", "S/e01.mkv"];
        let files = in_order(paths.iter().enumerate().map(|(i, p)| (i, p.to_string(), 1)).collect());
        let order: Vec<_> = files.iter().map(|f| (f.id, f.path.as_str(), f.index)).collect();
        assert_eq!(order, [(1, "S/e01.mkv", 4), (2, "S/e1.mkv", 2), (3, "S/e2.mkv", 1), (4, "S/e10.mkv", 0), (5, "S/extra.mkv", 3)]);
    }

    #[test]
    fn web_seed_lists() {
        let list = b"d8:announce3:x:y8:url-listl20:http://example.org/a21:https://example.org/b9:/4/items/ee";
        let urls: Vec<_> = url_list(list).iter().map(|u| u.to_string()).collect();
        assert_eq!(urls, ["https://example.org/b", "http://example.org/a"]);
        assert_eq!(url_list(b"d8:url-list20:http://example.org/ae").len(), 1);
        assert!(url_list(b"d4:infodee").is_empty());
    }
}
