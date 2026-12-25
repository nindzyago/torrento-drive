//! librqbit has no web seeds (BEP 19), and Internet Archive torrents live on them.
//! This is a BitTorrent peer on the loopback interface that "has" every piece of the torrents registered with it
//! and fetches a piece over HTTP when asked. librqbit talks to it like to any other peer, so piece hashes are
//! checked and the pieces a player waits for still come first.

use std::{
    collections::{HashMap, VecDeque},
    net::SocketAddr,
    sync::{Arc, Mutex},
    time::Duration,
};

use anyhow::{Context, bail};
use bytes::Bytes;
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::{TcpListener, TcpStream},
    sync::{OnceCell, Semaphore, mpsc},
};

const PROTOCOL: &[u8; 20] = b"\x13BitTorrent protocol";
/// Pieces kept in memory: enough for the requests in flight, small enough for a 2 GB box.
const PIECES_IN_MEMORY: usize = 12;
const PARALLEL_FETCHES: usize = 4;

pub struct WebFile {
    /// Path inside the torrent, already split.
    pub path: Vec<String>,
    pub len: u64,
}

pub struct WebTorrent {
    pub name: String,
    /// Several files: `<seed>/<name>/<path>`; a single file: `<seed>/<name>`, or the seed itself if it isn't a folder.
    pub multi_file: bool,
    pub seeds: Vec<url::Url>,
    pub piece_len: u64,
    pub files: Vec<WebFile>,
}

struct Entry {
    torrent: WebTorrent,
    total: u64,
    pieces: Mutex<VecDeque<(u32, Arc<OnceCell<Bytes>>)>>,
    fetches: Semaphore,
}

pub struct WebPeer {
    addr: SocketAddr,
    http: reqwest::Client,
    torrents: Mutex<HashMap<[u8; 20], Arc<Entry>>>,
}

impl WebPeer {
    pub async fn start(http: reqwest::Client) -> anyhow::Result<Arc<Self>> {
        let listener = TcpListener::bind(("127.0.0.1", 0)).await?;
        let peer = Arc::new(Self {
            addr: listener.local_addr()?,
            http,
            torrents: Default::default(),
        });
        let accept = peer.clone();
        tokio::spawn(async move {
            loop {
                match listener.accept().await {
                    Ok((socket, _)) => {
                        let peer = accept.clone();
                        tokio::spawn(async move {
                            if let Err(e) = peer.serve(socket).await {
                                tracing::debug!("web peer connection: {e:#}");
                            }
                        });
                    }
                    Err(_) => tokio::time::sleep(Duration::from_millis(200)).await,
                }
            }
        });
        Ok(peer)
    }

    pub fn addr(&self) -> SocketAddr {
        self.addr
    }

    pub fn register(&self, info_hash: [u8; 20], torrent: WebTorrent) {
        let total = torrent.files.iter().map(|f| f.len).sum();
        self.torrents.lock().unwrap().entry(info_hash).or_insert_with(|| {
            Arc::new(Entry {
                torrent,
                total,
                pieces: Default::default(),
                fetches: Semaphore::new(PARALLEL_FETCHES),
            })
        });
    }

    async fn serve(self: Arc<Self>, mut socket: TcpStream) -> anyhow::Result<()> {
        socket.set_nodelay(true)?;
        let mut hello = [0u8; 68];
        tokio::time::timeout(Duration::from_secs(10), socket.read_exact(&mut hello)).await??;
        if &hello[..20] != PROTOCOL {
            bail!("not a BitTorrent handshake");
        }
        let info_hash: [u8; 20] = hello[28..48].try_into().unwrap();
        let entry = self.torrents.lock().unwrap().get(&info_hash).cloned().context("unknown torrent")?;

        let mut answer = Vec::with_capacity(68);
        answer.extend_from_slice(PROTOCOL);
        answer.extend_from_slice(&[0; 8]);
        answer.extend_from_slice(&info_hash);
        answer.extend_from_slice(b"-TF0100-");
        answer.extend((0..12).map(|_| rand::random_range(b'a'..=b'z')));
        let pieces = entry.total.div_ceil(entry.torrent.piece_len) as usize;
        let mut have = vec![0xffu8; pieces.div_ceil(8)];
        if !pieces.is_multiple_of(8) {
            *have.last_mut().unwrap() = 0xff << (8 - pieces % 8);
        }
        answer.extend_from_slice(&(have.len() as u32 + 1).to_be_bytes());
        answer.push(5); // bitfield
        answer.extend_from_slice(&have);
        answer.extend_from_slice(&[0, 0, 0, 1, 1]); // unchoke
        let (mut rd, mut wr) = socket.into_split();
        wr.write_all(&answer).await?;

        let (tx, mut rx) = mpsc::channel::<Vec<u8>>(64);
        let writer = tokio::spawn(async move {
            while let Some(message) = rx.recv().await {
                if wr.write_all(&message).await.is_err() {
                    break;
                }
            }
        });
        // a failed fetch drops the connection: librqbit gives the pieces to other peers and dials this one again
        let (failed, mut failure) = mpsc::channel::<anyhow::Error>(1);
        let result = loop {
            let mut len = [0u8; 4];
            tokio::select! {
                r = rd.read_exact(&mut len) => if let Err(e) = r { break Err(e.into()) },
                Some(e) = failure.recv() => break Err(e),
            }
            let len = u32::from_be_bytes(len) as usize;
            if len > 1 << 20 {
                break Err(anyhow::anyhow!("message of {len} bytes"));
            }
            let mut message = vec![0u8; len];
            if let Err(e) = rd.read_exact(&mut message).await {
                break Err(e.into());
            }
            if len != 13 || message[0] != 6 {
                continue; // only requests matter
            }
            let word = |i: usize| u32::from_be_bytes(message[i..i + 4].try_into().unwrap());
            let (piece, begin, size) = (word(1), word(5), word(9));
            let (peer, entry, tx, failed) = (self.clone(), entry.clone(), tx.clone(), failed.clone());
            tokio::spawn(async move {
                match peer.piece(&entry, piece).await {
                    Ok(data) => {
                        let Some(block) = data.get(begin as usize..begin as usize + size as usize) else { return };
                        let mut out = Vec::with_capacity(13 + block.len());
                        out.extend_from_slice(&(9 + block.len() as u32).to_be_bytes());
                        out.push(7); // piece
                        out.extend_from_slice(&piece.to_be_bytes());
                        out.extend_from_slice(&begin.to_be_bytes());
                        out.extend_from_slice(block);
                        let _ = tx.send(out).await;
                    }
                    Err(e) => {
                        let _ = failed.try_send(e);
                    }
                }
            });
        };
        writer.abort();
        result
    }

    async fn piece(&self, entry: &Entry, index: u32) -> anyhow::Result<Bytes> {
        let cell = {
            let mut pieces = entry.pieces.lock().unwrap();
            match pieces.iter().position(|(i, _)| *i == index) {
                Some(at) => pieces[at].1.clone(),
                None => {
                    if pieces.len() >= PIECES_IN_MEMORY {
                        pieces.pop_front();
                    }
                    let cell = Arc::new(OnceCell::new());
                    pieces.push_back((index, cell.clone()));
                    cell
                }
            }
        };
        cell.get_or_try_init(|| async {
            let _permit = entry.fetches.acquire().await?;
            let mut last = None;
            for seed in &entry.torrent.seeds {
                match self.fetch(entry, seed, index).await {
                    Ok(data) => return Ok(data),
                    Err(e) => last = Some(e),
                }
            }
            Err(last.unwrap_or_else(|| anyhow::anyhow!("no web seeds")))
        })
        .await
        .cloned()
    }

    async fn fetch(&self, entry: &Entry, seed: &url::Url, index: u32) -> anyhow::Result<Bytes> {
        let start = index as u64 * entry.torrent.piece_len;
        let end = (start + entry.torrent.piece_len).min(entry.total);
        if start >= end {
            bail!("no piece {index}");
        }
        let mut out = Vec::with_capacity((end - start) as usize);
        for (file, from, to) in parts(&entry.torrent.files, start, end) {
            let url = file_url(&entry.torrent, seed, file)?;
            let response = self
                .http
                .get(url)
                .header("Range", format!("bytes={from}-{}", to - 1))
                .send()
                .await?
                .error_for_status()?;
            let whole = from == 0 && to == entry.torrent.files[file].len;
            if response.status().as_u16() != 206 && !whole {
                bail!("the web seed ignores ranges");
            }
            let body = response.bytes().await?;
            if body.len() as u64 != to - from {
                bail!("the web seed sent {} bytes instead of {}", body.len(), to - from);
            }
            out.extend_from_slice(&body);
        }
        Ok(out.into())
    }
}

/// The parts of files that make up the bytes `start..end` of the torrent: (file, from, to).
fn parts(files: &[WebFile], start: u64, end: u64) -> Vec<(usize, u64, u64)> {
    let (mut out, mut offset) = (vec![], 0);
    for (i, f) in files.iter().enumerate() {
        let (from, to) = (start.max(offset), end.min(offset + f.len));
        if from < to {
            out.push((i, from - offset, to - offset));
        }
        offset += f.len;
    }
    out
}

fn file_url(t: &WebTorrent, seed: &url::Url, file: usize) -> anyhow::Result<url::Url> {
    let mut url = seed.clone();
    if !t.multi_file && !seed.path().ends_with('/') {
        return Ok(url);
    }
    {
        let mut path = url.path_segments_mut().map_err(|_| anyhow::anyhow!("bad web seed address"))?;
        path.pop_if_empty().push(&t.name);
        if t.multi_file {
            path.extend(&t.files[file].path);
        }
    }
    Ok(url)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn torrent(multi_file: bool, files: &[(&str, u64)]) -> WebTorrent {
        WebTorrent {
            name: "My album".into(),
            multi_file,
            seeds: vec![],
            piece_len: 10,
            files: files.iter().map(|(p, len)| WebFile { path: p.split('/').map(Into::into).collect(), len: *len }).collect(),
        }
    }

    #[test]
    fn a_piece_can_span_files() {
        let t = torrent(true, &[("a", 7), ("empty", 0), ("b", 2), ("c", 30)]);
        assert_eq!(parts(&t.files, 0, 10), [(0, 0, 7), (2, 0, 2), (3, 0, 1)]);
        assert_eq!(parts(&t.files, 10, 20), [(3, 1, 11)]);
    }

    #[test]
    fn addresses_are_escaped() {
        let seed = url::Url::parse("https://example.org/download/").unwrap();
        let t = torrent(true, &[("cd 1/01 what?.mp3", 5)]);
        assert_eq!(file_url(&t, &seed, 0).unwrap().as_str(), "https://example.org/download/My%20album/cd%201/01%20what%3F.mp3");
        let one = torrent(false, &[("My album", 5)]);
        assert_eq!(file_url(&one, &seed, 0).unwrap().as_str(), "https://example.org/download/My%20album");
        let direct = url::Url::parse("https://example.org/x.mp3").unwrap();
        assert_eq!(file_url(&one, &direct, 0).unwrap(), direct);
    }
}
