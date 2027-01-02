# Changelog

## 0.14.0

- The light bulb is in the player too: the film stops, you say what the app is missing, and the film goes on from the same place.
- A larger buffer: about 100 MB ahead on a box with 2 GB instead of 60, so a film rides out longer pauses of a slow release. It
  fills while the film plays; the wait before the start is as short as before.
- Back from a film's page brings favourites back exactly as they were, as it already does with Films and Series.

## 0.13.1

- Back from a film's page brings the catalogue back exactly as it was. Before, the row started from that film and then slid to its
  place, and the other row went back to its beginning.

## 0.13.0

- **Themes**: **Settings → Appearance** has three. *Classic* is the look from before the last version, with round buttons, and it is
  the one you get until you choose another. *Techno* is the look of the last version. *Omarchy* puts everything into windows with thin
  frames and a typewriter font, in the manner of Omarchy Linux. The colours are the same in all of them.
- **Fonts**: the font can be chosen apart from the theme: Roboto, Tektur with Golos, JetBrains Mono, Onest or Exo 2. What you pick
  is seen at once.

## 0.12.0

- A new look: titles in Tektur, everything else in Golos Text, buttons and cards with softer corners, and a soft glow around
  whatever has the focus. The colours stay as they were.
- The screen shown while a film loads is made anew: the film's name instead of the file's, its poster, the percent and how many
  seconds are left. Nothing jumps on it any more, and "nobody is sharing" appears only after the search had its time, together
  with a button to other releases. **Cancel** goes back.
- Long titles in two lines no longer run into each other.

## 0.11.0

- Genres: next to the name of Films, Series and the other screens of the catalogue one can pick comedy, drama, horror and so on,
  and both rows show only those. Genres come from the trackers themselves: from RuTracker's titles and from Rutor's release
  pages, which are read little by little in the background, so the first time some films join their genres a few minutes later.
- Favourites tell films and series apart: once there are both, the top has All, Films, Series and so on, next to your own lists.
- The screens beside Search slide in from the first time on, instead of appearing at once.

## 0.10.0

- Favourites: hold OK on a film, or press the heart on its page, and it is kept behind the heart at the top. Those who want can
  sort favourites into lists of their own ("For kids", "Watch later"…); without lists there is just one shelf of films.
- Films and series have screens of their own beside Search, switched at the top of the home screen: each with a row of popular
  and a row of new releases, gathered from all trackers, with big posters. The New and Popular tabs at the bottom are gone;
  "Continue watching" stays there.
- **Settings → Home screen** chooses the screens: cartoons, anime, documentaries and the rest can be added. With all of them off
  there is only Search, without the menu.

## 0.9.1

- New and Popular scroll smoothly on TV boxes. The picture behind the home screen is no longer put together again for every
  frame, and posters on cards take a quarter of the memory.
- The RuTracker page the app keeps in the background is no longer drawn while it is hidden. Before, it kept redrawing the
  whole screen all the time, even when nothing moved.

## 0.9.0

- Wishes: the light bulb next to settings lets you say what the app is missing, in Russian or English. The app shows what it
  heard and sends it to the author only after **Send**; without a connection it is kept and sent later. What is sent is in
  [PRIVACY.md](PRIVACY.md).

## 0.8.1

- The app no longer asks about anonymous statistics on the first start. They are on unless switched off in
  **Settings → About**; whoever chose **Don't send** in 0.8.0 stays switched off. What is counted has not changed: no
  identifiers, queries or titles, see [PRIVACY.md](PRIVACY.md).

## 0.8.0

- Anonymous statistics: how many devices use the app, which features, which errors (player errors with the video and audio
  format and what was done just before). No identifiers, queries or titles; the app asks first and **Settings → About** has a
  switch. See [PRIVACY.md](PRIVACY.md).

## 0.7.1

- Player: a film no longer stops with "timeout" when a part of it is slow to come. The player waits
  as long as it takes and goes on by itself; before, it gave up after about 40 seconds and offered
  another player.
- Player: after any other error it tries the same place again, twice, then steps 10 seconds over it
  if the trouble is in the file or the sound. Only then does it show the error, now with **Try again**
  beside **Other player**.
- Settings: **Playback log** lists errors and long waits with details (what was playing, seeders,
  memory). It is kept only on the device.

## 0.7.0

- The torrent engine is now inside the app. **TorrServe and TorrServer are no longer needed**:
  nothing to install, start or keep running. The engine is written in Rust on top of librqbit.
- Films stream through a memory cache (about 96 MB on a box with 2 GB, more on bigger ones);
  nothing is written to the box's storage.
- Peers can connect to the app from outside: it asks the router to open a port over UPnP while it
  runs, as TorrServer did.
- Releases opened before open again without the tracker, as they did with TorrServer. Those
  TorrServer remembered from earlier versions are fetched from the tracker once more.
- Another player (NOVA and so on) still works: the app keeps the engine running meanwhile.
- The LG (webOS) version still uses TorrServer.

## 0.6.7

- A release that TorrServer already has (one opened before, such as a series you are watching)
  opens straight from TorrServer, without fetching its .torrent from the tracker again. So
  **Continue watching** and releases opened earlier work even while RuTracker doesn't answer.

## 0.6.6

- The app's own search keyboard from 0.6.4 is back (0.6.5 was a rollback build of 0.6.3, made to
  check whether 0.6.4 broke search; it didn't).
- RuTracker no longer freezes search and opening releases when the site doesn't answer (for example
  when the connection is set to **Direct** on a network that silently drops RuTracker). A page now
  gets 25 s instead of 60, and after one page times out everything else on RuTracker fails at once
  for a minute instead of each waiting its own turn behind the shelves and posters. Before, a search
  could sit on "Searching RuTracker, Rutor…" for minutes.
- Search shows the other trackers' results after at most 45 s, with "RuTracker: did not answer",
  instead of waiting for every tracker.

## 0.6.4

- Home: search has its own on-screen keyboard instead of the box's system one. A recent query
  picked under the search field opens it with the highlight already on **Search**, so one press
  of OK (or ✕ / A on a gamepad) runs it; to correct it first, move to the letters. The system
  keyboard can't be told where to start and always put the highlight in the middle of the letters.
- The keyboard has Russian and English letters, digits, space, delete and **Clear**; Back closes
  it, Up from the top row returns to the field. It opens over the shelves, so nothing below moves.
  Typing on a hardware keyboard or the remote's number keys still works; on a gamepad X deletes
  and Y adds a space.

## 0.6.3

- Player: the **Play / Pause** button keeps one width. In Russian "Смотреть" is longer than
  "Пауза", so the button changed size with every press.

## 0.6.2

- Player: sound in AC3, E-AC3, DTS and TrueHD now plays on every box. Audio is decoded by FFmpeg
  inside the app instead of the box's own decoders, which many TVs lack or handle badly: on such
  releases (most dubbed 1080p series) the video played in silence or only one dub had sound.
- Player: one **Audio & subtitles** button instead of two. It opens a panel on the right with
  every dub and subtitle track (name, language, 5.1) and a check mark on the one playing; the
  choice applies at once, Back closes the panel.
- Home: a recent query picked under the search field now goes into the field with the keyboard
  open, ready to be corrected; the keyboard's search key runs it.
- Buttons no longer get their rounded ends cut off when focused, and rows of buttons have a
  little more room between them.

## 0.6.1

- ByeDPI: when the network drops packets silently instead of resetting the connection, every
  strategy now gets its turn within one connection check. Before, a check tried only the first
  one and reported the tracker as unreachable.
- Settings → Connection → Diagnostics: a one-screen report of what stands between the app and each
  tracker (the provider's DNS against an independent one, a direct connection, and every ByeDPI
  strategy on its own), made to be photographed and sent to the developer.

## 0.6.0

- New look for the name: Torrento is becoming a family of apps (Drive, then Play, Music…), and
  Drive gets the family's mark, a ring of twelve pieces with a play sign in the middle. New app
  icon, TV banner and logo on the home screen and on webOS. Sources and the generator are in
  `art/brand/`.
- Easier to read from the couch: six text sizes instead of twenty-two, nothing smaller than 14sp,
  spacing on a 4dp grid, and the outlines of the search field and buttons are visible at rest.
- Home: the keyboard opens only when you press OK on the search field, so moving through it with
  the remote no longer traps you in the keyboard. Without TorrServer the focus starts on
  **Install TorrServe**. The RuTracker sign-in note scrolls with the shelves instead of covering
  them, rows run to the edge of the screen, and shelf cards say how many seeds there are.
- Search: Up from the results goes to the selected category, not the nearest one. Without a
  RuTracker sign-in the search no longer opens RuTracker's robot check. While searching, the
  screen shows placeholder rows and which trackers it is asking.
- Release screen: when TorrServer is not running it says so and offers **Open TorrServe** (or
  **Install TorrServe**) and **Try again**, instead of an error with nothing to press.
- Player: **Other player** shows only when another video player is installed; otherwise the first
  button after an error is **Try again**.
- Russian: seeds, peers and connections agree with their number, sizes read «14,29 ГБ», and the
  texts no longer assume the viewer is a man.

## 0.5.1

- RuTracker no longer signs you out on its own. Before, any page that came back without your
  username (an error page, a page still loading, a redirect) dropped the sign-in, and the New and
  Popular shelves load many pages at every start. Now the app signs out only when RuTracker itself
  shows its sign-in form, twice, the second time on its home page; anything else is an error to
  retry.
- The RuTracker session is kept: the cookies are written to disk after every page and a copy is
  kept in the app's settings. If the built-in browser loses them (an app or WebView update), the
  copy is put back at start.

## 0.5.0

- Release screen: what used to be a list of files is now the release's page. Poster, title and
  original title, year, country, genre, length, director, cast, translation, quality and the plot,
  read from the release's page on the tracker (Rutor and RuTracker); seeds, peers, size, when it
  was added and the live speed on the left; episodes below. The background is the blurred poster.
- Nothing starts by itself any more, even a single file: focus waits on **Watch**, or
  **Continue · episode N** / **Continue from 12:40** for something already started. A card in
  Continue watching on the home screen still resumes right away.
- The plot shows five lines; OK on it shows all of it.
- Trackers: a new optional `details(item)` and a shared description reader (see CONTRIBUTING.md).

## 0.4.1

- RuTracker posters on the New and Popular shelves: a poster lookup is no longer cancelled
  when its card scrolls away or the tab changes, and posters found are kept on disk, so they
  are not fetched again on every start.
- Bottom panel: Left/Right on the tabs only switch tabs; Down or OK goes into the cards. After
  coming back from a release, returning to its tab no longer pulls focus down into the shelf.

## 0.4.0

- New and popular on every tracker: the home screen's bottom handle is now three tabs,
  Continue watching · New · Popular. New and Popular show ten releases per tracker section,
  under the tracker's own section names, with posters, quality, seeds and size; a filter picks
  one tracker. Back from a release opened there returns to the same card.
- Rutor: Popular is its top of the last 24 hours, New the newest releases of each category.
- RuTracker (after sign-in): sections are the site's top-level forums; New is sorted by
  registration date, Popular by seeders over the last week.
- Video sections are on by default; any section of each tracker can be switched on or off in
  Settings → Trackers. Shelves refresh on app start at most every three hours and are kept on
  disk, nothing runs while the app is closed.
- A new tracker can offer shelves with two optional members (see CONTRIBUTING.md).

## 0.3.1

- The backdrop no longer jumps when the on-screen keyboard opens or closes for typed search.
- Player: the first OK press only brings up the overlay; pause is the second press. OK, then
  up and left/right seeks without stopping the video.

## 0.3.0

- Settings screen behind a gear button on the home screen: connection, trackers, TorrServer,
  language, about. The language and trackers buttons moved there.
- Connection to trackers: Automatic, Direct and ByeDPI (byedpi running inside the app, no VPN).
  A check shows which trackers open and how; the home screen warns when one doesn't.
- Trackers can be switched off; switched-off trackers take no part in searches.
- TorrServer settings: status with the server version, open / install / reinstall TorrServe and
  the install steps.
- Connection methods are pluggable like trackers and languages (see CONTRIBUTING.md).

## 0.2.2

- New default backdrop: an original sunset scene on the right of the home screen, fading out
  softly toward the voice button. A personal `backdrop.png` still replaces it.
- README screenshots show the new backdrop.

## 0.2.1

- "Install TorrServe" button on the home screen: downloads the latest TorrServe from GitHub
  and installs it; the hint also gives its Downloader code.

## 0.2.0

- First public release.
- Built-in player with next-episode auto-play and resume.
- Home screen: voice and typed search with history, "Continue watching" shelf.
- Trackers: RuTracker (sign-in on the site) and Rutor.
- English and Russian; spoken-query and category words live in language packs.
- Shows how to install or start TorrServe when it isn't running.
- Offers updates from GitHub releases.
