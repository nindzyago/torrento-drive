librqbit 9.0.1 (Apache-2.0), without its web UI, examples and test resources. Changes for Torrento Drive, each marked
`torrento-drive` in the source:

- `ManagedTorrent::forget_pieces`: a piece that was downloaded can be dropped and downloaded again later, so a film
  larger than the device can be streamed through a cache of limited size. `TorrentStorage::drop_piece` frees its data.
- `STREAMS_LOOKAHEAD`: how far ahead the streams of a torrent download, together; it was 32 MB for each.
- A stream that starts or moves on wakes idle peers at once; they used to look for new work every 5 seconds.
- A stream whose piece was dropped between the check and the read waits for it again instead of failing.
- While something is streamed, peers share pieces chunk by chunk, the nearest to the player first
  (`src/stream_picker.rs`); a piece used to come from a single peer. A seek cancels what is no longer needed, a chunk
  that takes too long is asked for again elsewhere, and so is everything asked of a peer that chokes us.
- Requests to a peer cover about 1.5 seconds of what it sends instead of always 2 MB.
- A request for a piece that has been dropped is ignored; it used to cost the connection.
- A lost peer is tried again after 3 seconds, not 10, and at once when a stream starts with few peers connected.
- `live_peers` counts connected peers and seeders.
