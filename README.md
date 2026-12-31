# Torrento Drive

A lightweight Android TV app for watching torrents from the couch: say or type a title, pick
a release, and it starts playing, with no full download first. The torrent engine is inside the
app: nothing else to install or start.

Built for the remote: D-pad navigation everywhere, voice search, a built-in player that goes on
to the next episode by itself, and a "Continue watching" shelf.

**Русская версия: [README.ru.md](README.ru.md)**

![Home screen](docs/screenshots/home.jpg)

## Install on your TV

It takes a couple of minutes and only the TV remote. The free **Downloader** app brings
Torrento Drive to the TV.

### 1. Install Downloader

On the TV open Google Play (the Amazon Appstore on Fire TV), search for **Downloader**
(by AFTVnews) and install it.

### 2. Install Torrento Drive

1. Open Downloader. In the field *Enter a URL or Search Term* type the code **`6719325`** and
   press **Go**.
2. The APK downloads. If Android asks whether Downloader may install apps, open the settings it
   offers, allow it, go back and press **Install**.
3. Open Torrento Drive from the TV's app list. Allow the microphone for voice search.
4. That's it: press **Speak** and say a title, or type it. Rutor works right away; for
   RuTracker open **Settings** (the gear at the top right) → **Trackers** and sign in on its
   own website.

Versions before 0.7 needed a second app, **TorrServe**. This app doesn't use it any more: if
nothing else on your network does (the LG TV version still does), you can uninstall it.

### Updates

The app checks GitHub for a new version when it starts and shows an **Update** button next to
the gear. Press it and confirm the installation. **Settings → About** checks on demand.

### Without the codes

Instead of a code you can type the full address into Downloader:

```
https://github.com/nindzyago/torrento-drive/releases/latest/download/torrento-drive.apk
```

Or download `torrento-drive.apk` from
[Releases](https://github.com/nindzyago/torrento-drive/releases/latest) and install it with
`adb install torrento-drive.apk` or from a USB stick with any file manager.

## Screenshots

| Search history | Continue watching | Settings |
|---|---|---|
| ![](docs/screenshots/history.jpg) | ![](docs/screenshots/continue.jpg) | ![](docs/screenshots/settings.jpg) |

## Features

- **Search several trackers at once.** Results are merged, sorted by seeds and grouped by
  category (movies, series, animation, documentary, sports, music).
- **Voice search** from the remote: "find me Dune in 4K" searches for *Dune* in 2160p. Two
  search histories — what you typed and what you said.
- **Wishes by voice**: the light bulb next to settings. Say what the app is missing, check the text and
  send it to the author.
- **Streams instead of downloading.** Only the part around the place you are watching is downloaded,
  into a memory cache of 64 to 256 MB; nothing is written to the TV's storage. A buffering
  screen shows seeds, peers and speed and the video starts once the buffer is ready.
- **Built-in player** (Media3) with next-episode auto-play and resume where you stopped.
  Any external player can still be used.
- **Release screen**: poster, plot, year, country, genre, director, cast, translation and quality
  from the release's own page, the torrent's seeds, size and speed, then the episodes. Nothing
  starts by itself: press **Watch** (or **Continue · episode N**).
- **Favourites**: hold OK on a film to keep it; sort them into lists of your own if you like.
- **Continue watching** with posters taken from the release description.
- **Films and series** on screens of their own beside Search: popular and new releases of all trackers
  together. *Settings → Home screen* adds cartoons, anime and more, or leaves only Search.
- **Sign in on the tracker's own website.** Trackers that need an account open in a built-in
  browser with a D-pad mouse cursor; the app never sees your password, it only keeps the
  site's session cookies.
- **Settings** behind the gear: connection, trackers (switch each on or off, sign in),
  language, updates.
- **Pluggable trackers, languages and connection methods** — see
  [CONTRIBUTING.md](CONTRIBUTING.md).

Trackers included today: **RuTracker** (sign-in required) and **Rutor**.
Languages: English and Russian. By default the app follows the system language (English if it
doesn't have it); **Settings → Language** switches it.

### Connection to trackers

Some networks don't let you reach tracker websites. **Settings → Connection** shows which
trackers open and how, and offers:

- **Automatic** (default): directly first; if a tracker doesn't open, the other methods are
  tried one by one and the one that works is used.
- **Direct**: an ordinary connection.
- **ByeDPI**: [byedpi](https://github.com/hufrea/byedpi) runs inside the app (no VPN, no extra
  app) and changes how the start of each connection is sent, which helps where network filters
  recognize tracker sites by name.

Only searching goes this way — tracker pages, `.torrent` files and posters. The torrent
engine always connects to other peers directly.

## Requirements

- An Android TV / Google TV device, Android 9 (API 28) or newer.
- For voice search: a remote with a microphone and Google speech recognition on the device.

## Build from source

You need JDK 17 and the Android SDK (platform 37.2) with NDK 29.0.14206865 and CMake 3.31.6
(they build byedpi; `sdkmanager "ndk;29.0.14206865" "cmake;3.31.6"`). The torrent engine needs
[Rust](https://rustup.rs) with `cargo install cargo-ndk` and
`rustup target add armv7-linux-androideabi aarch64-linux-android`.

```bash
(cd engine && cargo test --lib)
tools/engine.sh
./gradlew testDebugUnitTest assembleDebug
adb connect <tv-ip>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

A debug build is signed with your local debug key, so it can't be installed over a release
build from GitHub (or the other way round): uninstall one first.

For the emulator build the engine with `tools/engine.sh x86_64` and add `-Pabis=x86_64` to the
Gradle command. To try the engine on a computer, without Android:
`cd engine && cargo run --release --example play -- "<magnet link or .torrent file>"`.

### Test builds on the home network

`tools/lan.sh` builds **Torrento Drive Test**, a separate app that lives beside the released one,
and serves it from your computer. Open the address it prints in Downloader to install it. After
that the app finds each next `tools/lan.sh` build by itself, the way it finds releases on GitHub.

Handy for development — open the app with a query, without voice:

```bash
adb shell am start -n io.github.nindzyago.torrentodrive/.MainActivity --es query "big buck bunny"
```

### Personal background picture

Drop any image at `app/src/main/res/drawable-nodpi/backdrop.png` and rebuild: it replaces the
default picture on the right of the screens, with the same soft edges. The file is git-ignored,
so your picture stays in your own build.

## Releasing (maintainers)

Releases are built and signed by GitHub Actions ([release.yml](.github/workflows/release.yml)).

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`, add a section to
   [CHANGELOG.md](CHANGELOG.md).
2. Merge it into `main`. When `main` has a `versionName` that has no release yet, the workflow
   builds `torrento-drive.apk`, signs it and publishes it as release `v<versionName>`, creating
   the tag. (Pushing a tag like `v0.2.0` by hand still works.)
   `releases/latest/download/torrento-drive.apk` then points to it, so the Downloader code
   never changes. Merges without a version bump publish nothing.

The signing key lives outside the repository. The workflow reads it from these secrets:
`RELEASE_KEYSTORE_BASE64` (the `.jks` file, base64), `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Locally the same names go into a git-ignored
`keystore.properties` (with `RELEASE_STORE_FILE` pointing to the `.jks`). **Back the key up:**
an app signed with a different key can't update an installed one.

## How it works

```
voice / keyboard ─► SearchQuery ─► every TrackerProvider.search() in parallel
                                      │
                    pick a release ◄──┘
                         │ TrackerProvider.source(): magnet link or .torrent bytes
                         ▼
                  engine/ (Rust, librqbit), in the app's process:
                  peers ─► pieces around the player's position ─► memory cache
                         │ http://127.0.0.1:<port>/<token>/...
                         ▼
                  built-in player (or an external one)
```

Notes from real devices:

- Some trackers sit behind Cloudflare. Their traffic goes through an in-app WebView — a real
  browser engine — and when Cloudflare asks for a human check, the page is shown with the
  D-pad cursor so you can click it. The app does not try to bypass such checks.
- On some boxes the remote's microphone reaches apps only after the remote audio service has
  rerouted it. `VoiceWarmup` opens the microphone for a moment before starting recognition
  and releases it right away; this makes voice work on such devices.

## Anonymous statistics

Releases can count how many devices use the app and which errors happen, without identifiers, queries or titles. They are
on by default; the switch is in **Settings → About**. The full list is in
[PRIVACY.md](PRIVACY.md), along with what a wish sends; the server is in [analytics/](analytics).

## Disclaimer

Torrento Drive is a search front-end and a BitTorrent client. It does not host or index any
content. Like any BitTorrent client, while you watch it shares the parts it has with other peers. You are responsible for what you search for and play, and
for complying with the laws of your country and the rules of the trackers you use.

"Torrento Drive" is an independent hobby project, not affiliated with any film studio or
franchise.

## License

[MIT](LICENSE). The torrent engine is built on [librqbit](https://github.com/ikatson/rqbit)
(Apache-2.0), included with small changes in `engine/vendor`.
[byedpi](https://github.com/hufrea/byedpi) (MIT, © hufrea) is included unchanged
in `app/src/main/cpp/byedpi`.
