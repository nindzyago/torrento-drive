//! torrento-drive: decides which chunk to ask a peer for while a file is being streamed.
//!
//! librqbit gives a whole piece to one peer. That is fine for a download, but a player waits for one particular
//! piece, and pieces of a film are up to 16 MB: one slow peer would hold the picture. Here every peer takes the next
//! chunk nobody was asked for, starting from the player's position, so the nearest piece comes from all peers at once.
//! A chunk that takes too long is asked for again from someone else.

use std::{
    collections::{HashMap, HashSet},
    time::{Duration, Instant},
};

use librqbit_core::lengths::{ChunkInfo, Lengths, ValidPieceIndex};

use crate::{chunk_tracker::ChunkTracker, type_aliases::PeerHandle};

/// After this long another peer is asked for the same chunk.
const OVERDUE: Duration = Duration::from_millis(1500);
/// The same for the piece a player is waiting for right now, once all of it was asked for.
const OVERDUE_WAITING: Duration = Duration::from_millis(500);
/// Of how many peers a chunk is asked at a time.
const MAX_ASKED: usize = 3;
/// Pieces at the front of the queue whose overdue chunks come before anything new.
const URGENT_PIECES: usize = 2;

struct InProgress {
    started: Instant,
    /// Chunks before this one were asked for at least once.
    fresh: u32,
    /// Chunks whose peer went away.
    returned: Vec<u32>,
    asked: HashMap<u32, Vec<(PeerHandle, Instant)>>,
    /// Set for a piece that came out broken: it is downloaded again from one peer, to know whom to blame.
    only: Option<PeerHandle>,
}

#[derive(Default)]
pub(crate) struct StreamPicker {
    pieces: HashMap<ValidPieceIndex, InProgress>,
    broken: HashSet<ValidPieceIndex>,
}

impl StreamPicker {
    pub fn contains(&self, piece: ValidPieceIndex) -> bool {
        self.pieces.contains_key(&piece)
    }

    /// The chunk to ask this peer for. `wanted`: pieces the streams need, the most urgent first. `waiting`: says
    /// whether a player has run into this piece and stands still.
    pub fn next(
        &mut self,
        chunks: &ChunkTracker,
        wanted: impl Iterator<Item = ValidPieceIndex>,
        waiting: impl Fn(ValidPieceIndex) -> bool,
        peer: PeerHandle,
        peer_has: impl Fn(ValidPieceIndex) -> bool,
        now: Instant,
    ) -> Option<ChunkInfo> {
        let lengths = *chunks.get_lengths();
        let wanted: Vec<_> = wanted.filter(|p| !chunks.is_piece_have(*p) && peer_has(*p)).collect();
        for piece in wanted.iter().take(URGENT_PIECES) {
            if let Some(chunk) = self.overdue(&lengths, *piece, peer, now, OVERDUE) {
                return Some(chunk);
            }
        }
        for piece in wanted.iter().take(URGENT_PIECES).filter(|p| waiting(**p)) {
            if let Some(chunk) = self.fresh(chunks, *piece, peer, now) {
                return Some(chunk);
            }
            if let Some(chunk) = self.overdue(&lengths, *piece, peer, now, OVERDUE_WAITING) {
                return Some(chunk);
            }
        }
        for piece in &wanted {
            if let Some(chunk) = self.fresh(chunks, *piece, peer, now) {
                return Some(chunk);
            }
        }
        wanted.iter().skip(URGENT_PIECES).find_map(|p| self.overdue(&lengths, *p, peer, now, OVERDUE))
    }

    fn fresh(&mut self, chunks: &ChunkTracker, piece: ValidPieceIndex, peer: PeerHandle, now: Instant) -> Option<ChunkInfo> {
        let lengths = chunks.get_lengths();
        let only = self.broken.contains(&piece).then_some(peer);
        let p = self.pieces.entry(piece).or_insert_with(|| InProgress {
            started: now,
            fresh: 0,
            returned: vec![],
            asked: HashMap::new(),
            only,
        });
        if p.only.is_some_and(|o| o != peer) {
            return None;
        }
        loop {
            let index = match p.returned.pop() {
                Some(index) => index,
                None if p.fresh < lengths.chunks_per_piece(piece) => {
                    p.fresh += 1;
                    p.fresh - 1
                }
                None => return None,
            };
            let chunk = chunk_info(lengths, piece, index)?;
            if !chunks.is_chunk_written(&chunk) {
                p.asked.entry(index).or_default().push((peer, now));
                return Some(chunk);
            }
        }
    }

    fn overdue(
        &mut self,
        lengths: &Lengths,
        piece: ValidPieceIndex,
        peer: PeerHandle,
        now: Instant,
        after: Duration,
    ) -> Option<ChunkInfo> {
        let p = self.pieces.get_mut(&piece)?;
        if p.only.is_some() {
            return None;
        }
        let (index, asked) = p
            .asked
            .iter_mut()
            .filter(|(_, asked)| {
                asked.len() < MAX_ASKED
                    && asked.iter().all(|(other, at)| *other != peer && now.duration_since(*at) >= after)
            })
            .min_by_key(|(index, _)| **index)?;
        asked.push((peer, now));
        chunk_info(lengths, piece, *index)
    }

    /// The chunk is in.
    pub fn on_written(&mut self, chunk: &ChunkInfo) {
        if let Some(p) = self.pieces.get_mut(&chunk.piece_index) {
            p.asked.remove(&chunk.chunk_index);
        }
    }

    /// All chunks of the piece are in. Returns how long it took.
    pub fn on_complete(&mut self, piece: ValidPieceIndex) -> Option<Duration> {
        self.pieces.remove(&piece).map(|p| p.started.elapsed())
    }

    /// The piece turned out right.
    pub fn on_checked(&mut self, piece: ValidPieceIndex) {
        self.broken.remove(&piece);
    }

    /// The piece turned out wrong. True if it all came from one peer, who is to blame.
    pub fn on_broken(&mut self, piece: ValidPieceIndex) -> bool {
        !self.broken.insert(piece)
    }

    /// This peer won't send what it was asked for: it left or choked us. Returns broken pieces it alone was
    /// downloading; what it has sent of them must be thrown away.
    pub fn release(&mut self, peer: PeerHandle) -> Vec<ValidPieceIndex> {
        let mut restart = vec![];
        self.pieces.retain(|piece, p| {
            if p.only == Some(peer) {
                restart.push(*piece);
                return false;
            }
            p.asked.retain(|index, asked| {
                asked.retain(|(other, _)| *other != peer);
                if asked.is_empty() {
                    p.returned.push(*index);
                }
                !asked.is_empty()
            });
            // the nearest first: they are taken from the end
            p.returned.sort_unstable_by(|a, b| b.cmp(a));
            true
        });
        restart
    }

    /// Stops downloading pieces no stream wants any more. Returns whom to tell.
    pub fn cancel_unwanted(&mut self, wanted: &HashSet<ValidPieceIndex>) -> HashSet<(PeerHandle, ValidPieceIndex)> {
        let mut tell = HashSet::new();
        self.pieces.retain(|piece, p| {
            let keep = wanted.contains(piece);
            if !keep {
                tell.extend(p.asked.values().flatten().map(|(peer, _)| (*peer, *piece)));
            }
            keep
        });
        tell
    }
}

fn chunk_info(lengths: &Lengths, piece: ValidPieceIndex, index: u32) -> Option<ChunkInfo> {
    lengths.iter_chunk_infos(piece).nth(index as usize)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{bitv::BitV, file_info::FileInfo, type_aliases::BF};
    use librqbit_core::constants::CHUNK_SIZE;

    fn peer(n: u16) -> PeerHandle {
        ([127, 0, 0, 1], n).into()
    }

    /// Three pieces of four chunks.
    fn tracker() -> ChunkTracker {
        let len = CHUNK_SIZE as u64 * 12;
        let lengths = Lengths::new(len, CHUNK_SIZE * 4).unwrap();
        let empty = || BF::from_boxed_slice(vec![0u8; lengths.piece_bitfield_bytes()].into_boxed_slice());
        let file = FileInfo { relative_filename: "f".into(), offset_in_torrent: 0, len, piece_range: 0..3, attrs: Default::default() };
        ChunkTracker::new(empty().into_dyn(), empty(), lengths, &vec![file]).unwrap()
    }

    fn pieces(t: &ChunkTracker) -> Vec<ValidPieceIndex> {
        (0..3).map(|i| t.get_lengths().validate_piece_index(i).unwrap()).collect()
    }

    fn pick(s: &mut StreamPicker, t: &ChunkTracker, p: u16, now: Instant) -> Option<(u32, u32)> {
        let c = s.next(t, pieces(t).into_iter(), |_| false, peer(p), |_| true, now)?;
        Some((c.piece_index.get(), c.chunk_index))
    }

    #[test]
    fn peers_share_the_first_piece() {
        let (t, mut s, now) = (tracker(), StreamPicker::default(), Instant::now());
        let got: Vec<_> = [1, 2, 1, 2, 3].map(|p| pick(&mut s, &t, p, now).unwrap()).into();
        assert_eq!(got, [(0, 0), (0, 1), (0, 2), (0, 3), (1, 0)]);
    }

    #[test]
    fn an_overdue_chunk_is_asked_from_someone_else() {
        let (t, mut s, now) = (tracker(), StreamPicker::default(), Instant::now());
        assert_eq!(pick(&mut s, &t, 1, now), Some((0, 0)));
        let later = now + OVERDUE;
        assert_eq!(pick(&mut s, &t, 1, later), Some((0, 1))); // not from the same peer
        assert_eq!(pick(&mut s, &t, 2, later), Some((0, 0)));
        assert_eq!(pick(&mut s, &t, 3, later), Some((0, 2))); // just asked again
    }

    #[test]
    fn a_player_that_stands_still_is_helped_sooner() {
        let (t, mut s, now) = (tracker(), StreamPicker::default(), Instant::now());
        let first = pieces(&t)[0];
        for _ in 0..4 {
            pick(&mut s, &t, 1, now);
        }
        let mut pick = |p, now| {
            let c = s.next(&t, pieces(&t).into_iter(), |p| p == first, peer(p), |_| true, now).unwrap();
            (c.piece_index.get(), c.chunk_index)
        };
        assert_eq!(pick(2, now), (1, 0)); // not overdue yet
        assert_eq!(pick(2, now + OVERDUE_WAITING), (0, 0));
        assert_eq!(pick(1, now + OVERDUE_WAITING), (1, 1)); // not from the same peer
    }

    #[test]
    fn a_leaving_peer_gives_its_chunks_back() {
        let (t, mut s, now) = (tracker(), StreamPicker::default(), Instant::now());
        for p in [1, 1, 2] {
            pick(&mut s, &t, p, now);
        }
        assert!(s.release(peer(1)).is_empty());
        let got: Vec<_> = (0..3).map(|_| pick(&mut s, &t, 3, now).unwrap()).collect();
        assert_eq!(got, [(0, 0), (0, 1), (0, 3)]);
    }

    #[test]
    fn a_broken_piece_is_repeated_from_one_peer() {
        let (t, mut s, now) = (tracker(), StreamPicker::default(), Instant::now());
        let first = pieces(&t)[0];
        assert!(!s.on_broken(first)); // came from several: nobody to blame yet
        assert_eq!(pick(&mut s, &t, 1, now), Some((0, 0)));
        assert_eq!(pick(&mut s, &t, 2, now), Some((1, 0)));
        assert_eq!(pick(&mut s, &t, 1, now), Some((0, 1)));
        assert_eq!(s.release(peer(1)), [first]);
        assert_eq!(pick(&mut s, &t, 2, now), Some((0, 0)));
        s.on_complete(first);
        assert!(s.on_broken(first));
    }

    #[test]
    fn a_seek_cancels_what_is_no_longer_needed() {
        let (t, mut s, now) = (tracker(), StreamPicker::default(), Instant::now());
        for _ in 0..5 {
            pick(&mut s, &t, 1, now);
        }
        let all = pieces(&t);
        let tell = s.cancel_unwanted(&HashSet::from([all[1]]));
        assert_eq!(tell, HashSet::from([(peer(1), all[0])]));
        assert!(!s.contains(all[0]) && s.contains(all[1]));
    }
}
