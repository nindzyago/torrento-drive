//! Where librqbit keeps pieces: in memory, never on disk. A film is larger than the free space of most TV boxes, so
//! only what the player needs around its position is kept; [`Cache::oldest_first`] says what to drop next.

use std::{
    collections::HashMap,
    path::Path,
    sync::{Arc, Mutex},
};

use anyhow::{Context, ensure};
use librqbit::{
    ManagedTorrentShared, TorrentMetadata,
    storage::{BoxStorageFactory, StorageFactory, StorageFactoryExt, TorrentStorage},
};
use librqbit_core::lengths::ValidPieceIndex;
use tokio::sync::Notify;

struct Piece {
    data: Box<[u8]>,
    /// When it was last read or written, by the cache's own clock.
    used: u64,
}

#[derive(Default)]
struct Pieces {
    map: HashMap<u32, Piece>,
    bytes: u64,
    clock: u64,
}

struct Layout {
    piece_len: u64,
    total: u64,
    /// Offset in the torrent and length of each file.
    files: Vec<(u64, u64)>,
}

pub struct Cache {
    limit: u64,
    pieces: Mutex<Pieces>,
    /// Rings when the cache has grown past its limit.
    pub full: Notify,
}

impl Cache {
    pub fn new(limit: u64) -> Arc<Self> {
        Arc::new(Self { limit, pieces: Default::default(), full: Notify::new() })
    }

    fn lock(&self) -> std::sync::MutexGuard<'_, Pieces> {
        self.pieces.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub fn bytes(&self) -> u64 {
        self.lock().bytes
    }

    pub fn over_limit(&self) -> bool {
        self.bytes() > self.limit
    }

    /// Pieces in memory, the ones untouched for longest first.
    pub fn oldest_first(&self) -> Vec<u32> {
        let pieces = self.lock();
        let mut all: Vec<_> = pieces.map.iter().map(|(id, p)| (p.used, *id)).collect();
        all.sort_unstable();
        all.into_iter().map(|(_, id)| id).collect()
    }

    pub fn clear(&self) {
        *self.lock() = Pieces::default();
    }
}

#[derive(Clone)]
pub struct CacheFactory(pub Arc<Cache>);

impl StorageFactory for CacheFactory {
    type Storage = CacheStorage;

    fn create(&self, _: &ManagedTorrentShared, metadata: &TorrentMetadata) -> anyhow::Result<CacheStorage> {
        let lengths = metadata.lengths();
        let layout = Layout {
            piece_len: lengths.default_piece_length() as u64,
            total: lengths.total_length(),
            files: metadata.file_infos.iter().map(|f| (f.offset_in_torrent, f.len)).collect(),
        };
        Ok(CacheStorage { cache: self.0.clone(), layout: Arc::new(layout) })
    }

    fn clone_box(&self) -> BoxStorageFactory {
        self.clone().boxed()
    }
}

pub struct CacheStorage {
    cache: Arc<Cache>,
    layout: Arc<Layout>,
}

impl Layout {
    /// The piece a span of a file lies in, and where in the piece. librqbit never crosses a piece in one call.
    fn locate(&self, file: usize, offset: u64, len: usize) -> anyhow::Result<(u32, std::ops::Range<usize>, usize)> {
        let (start, file_len) = *self.files.get(file).context("no such file")?;
        ensure!(offset + len as u64 <= file_len, "outside the file");
        let at = start + offset;
        let piece = at / self.piece_len;
        let piece_len = self.piece_len.min(self.total - piece * self.piece_len) as usize;
        let from = (at % self.piece_len) as usize;
        ensure!(from + len <= piece_len, "crosses a piece");
        Ok((piece.try_into()?, from..from + len, piece_len))
    }
}

impl TorrentStorage for CacheStorage {
    fn init(&mut self, _: &ManagedTorrentShared, _: &TorrentMetadata) -> anyhow::Result<()> {
        Ok(())
    }

    fn pread_exact(&self, file: usize, offset: u64, buf: &mut [u8]) -> anyhow::Result<()> {
        if buf.is_empty() {
            return Ok(());
        }
        let (id, span, _) = self.layout.locate(file, offset, buf.len())?;
        let mut pieces = self.cache.lock();
        pieces.clock += 1;
        let now = pieces.clock;
        let piece = pieces.map.get_mut(&id).context("the piece isn't in memory")?;
        piece.used = now;
        buf.copy_from_slice(&piece.data[span]);
        Ok(())
    }

    fn pwrite_all(&self, file: usize, offset: u64, buf: &[u8]) -> anyhow::Result<()> {
        if buf.is_empty() {
            return Ok(());
        }
        let (id, span, len) = self.layout.locate(file, offset, buf.len())?;
        let mut pieces = self.cache.lock();
        pieces.clock += 1;
        let now = pieces.clock;
        if !pieces.map.contains_key(&id) {
            pieces.map.insert(id, Piece { data: vec![0; len].into_boxed_slice(), used: now });
            pieces.bytes += len as u64;
            if pieces.bytes > self.cache.limit {
                self.cache.full.notify_one();
            }
        }
        let piece = pieces.map.get_mut(&id).context("just inserted")?;
        piece.used = now;
        piece.data[span].copy_from_slice(buf);
        Ok(())
    }

    fn on_piece_completed(&self, _: ValidPieceIndex) -> anyhow::Result<()> {
        if self.cache.over_limit() {
            self.cache.full.notify_one();
        }
        Ok(())
    }

    fn drop_piece(&self, id: ValidPieceIndex) {
        let mut pieces = self.cache.lock();
        if let Some(piece) = pieces.map.remove(&id.get()) {
            pieces.bytes -= piece.data.len() as u64;
        }
    }

    fn remove_file(&self, _: usize, _: &Path) -> anyhow::Result<()> {
        Ok(())
    }

    fn remove_directory_if_empty(&self, _: &Path) -> anyhow::Result<()> {
        Ok(())
    }

    fn ensure_file_length(&self, _: usize, _: u64) -> anyhow::Result<()> {
        Ok(())
    }

    fn take(&self) -> anyhow::Result<Box<dyn TorrentStorage>> {
        Ok(Box::new(CacheStorage { cache: self.cache.clone(), layout: self.layout.clone() }))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn storage(limit: u64) -> CacheStorage {
        // two files, 10 and 25 bytes, in pieces of 8: the second file starts in the middle of a piece
        let layout = Layout { piece_len: 8, total: 35, files: vec![(0, 10), (10, 25)] };
        CacheStorage { cache: Cache::new(limit), layout: Arc::new(layout) }
    }

    #[test]
    fn reads_back_what_was_written() {
        let s = storage(100);
        s.pwrite_all(1, 0, b"abcdef").unwrap(); // piece 1, from its third byte
        s.pwrite_all(1, 22, b"xyz").unwrap(); // piece 4, the short last one
        let mut buf = [0; 3];
        s.pread_exact(1, 2, &mut buf).unwrap();
        assert_eq!(&buf, b"cde");
        s.pread_exact(1, 22, &mut buf).unwrap();
        assert_eq!(&buf, b"xyz");
        assert_eq!(s.cache.bytes(), 8 + 3);
        assert!(s.pread_exact(0, 0, &mut buf).is_err()); // never written
        assert!(s.pwrite_all(1, 4, b"abcdef").is_err()); // crosses a piece
        assert!(s.pwrite_all(1, 24, b"ab").is_err()); // outside the file
    }

    #[test]
    fn the_piece_untouched_for_longest_goes_first() {
        let s = storage(16);
        s.pwrite_all(0, 0, b"a").unwrap(); // piece 0
        s.pwrite_all(1, 0, b"b").unwrap(); // piece 1
        s.pwrite_all(1, 6, b"c").unwrap(); // piece 2
        assert!(s.cache.over_limit());
        s.pread_exact(0, 0, &mut [0]).unwrap();
        assert_eq!(s.cache.oldest_first(), [1, 2, 0]);
    }
}
