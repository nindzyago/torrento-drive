//! Torrents opened before, by release title: their .torrent files are kept, so a release opens again at once and
//! without its tracker. Only the descriptions are kept, never the films.

use std::{
    path::{Path, PathBuf},
    sync::Mutex,
};

use serde::{Deserialize, Serialize};

const KEEP: usize = 300;

#[derive(Serialize, Deserialize, Clone)]
struct Entry {
    hash: String,
    title: String,
}

pub struct Library {
    folder: PathBuf,
    /// The last opened first.
    entries: Mutex<Vec<Entry>>,
}

impl Library {
    pub fn load(folder: PathBuf) -> anyhow::Result<Self> {
        std::fs::create_dir_all(&folder)?;
        let entries = std::fs::read(folder.join("library.json"))
            .ok()
            .and_then(|json| serde_json::from_slice(&json).ok())
            .unwrap_or_default();
        Ok(Self { folder, entries: Mutex::new(entries) })
    }

    fn file(&self, hash: &str) -> PathBuf {
        self.folder.join(format!("{hash}.torrent"))
    }

    pub fn find(&self, title: &str) -> Option<String> {
        if title.is_empty() {
            return None;
        }
        let entries = self.entries.lock().unwrap_or_else(|e| e.into_inner());
        let hash = entries.iter().find(|e| e.title == title)?.hash.clone();
        self.file(&hash).exists().then_some(hash)
    }

    pub fn torrent(&self, hash: &str) -> Option<Vec<u8>> {
        std::fs::read(self.file(hash)).ok()
    }

    pub fn save(&self, hash: &str, title: &str, torrent: &[u8]) -> anyhow::Result<()> {
        write(&self.file(hash), torrent)?;
        let mut entries = self.entries.lock().unwrap_or_else(|e| e.into_inner());
        // one torrent may be known under several titles, a title leads to one torrent
        let mut gone: Vec<_> = entries.extract_if(.., |e| e.title == title).collect();
        entries.insert(0, Entry { hash: hash.into(), title: title.into() });
        let keep = entries.len().min(KEEP);
        gone.extend(entries.split_off(keep));
        for old in gone {
            if !entries.iter().any(|e| e.hash == old.hash) {
                let _ = std::fs::remove_file(self.file(&old.hash));
            }
        }
        write(&self.folder.join("library.json"), &serde_json::to_vec(&*entries)?)
    }
}

/// All or nothing: a box may lose power at any moment.
fn write(path: &Path, data: &[u8]) -> anyhow::Result<()> {
    let part = path.with_extension("part");
    std::fs::write(&part, data)?;
    std::fs::rename(&part, path)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::Library;

    #[test]
    fn remembers_by_title() {
        let folder = std::env::temp_dir().join(format!("torrento-library-{}", rand::random::<u32>()));
        let library = Library::load(folder.clone()).unwrap();
        library.save("aa", "Film [1080p]", b"one").unwrap();
        library.save("bb", "Film [1080p]", b"two").unwrap();
        for i in 0..super::KEEP {
            library.save(&format!("s{i}"), &format!("Series {i}"), b"x").unwrap();
        }
        assert_eq!(library.find("Film [1080p]"), None); // pushed out
        let library = Library::load(folder.clone()).unwrap();
        assert_eq!(library.find("Series 5").as_deref(), Some("s5"));
        assert_eq!(library.torrent("s5").as_deref(), Some(&b"x"[..]));
        assert_eq!(library.find(""), None);
        assert!(!folder.join("aa.torrent").exists() && !folder.join("bb.torrent").exists());
        std::fs::remove_dir_all(folder).unwrap();
    }
}
