# Contributing

Thanks for helping! The most useful contribution is usually **a new tracker** — it is one
Kotlin file plus one line of registration.

## Adding a tracker

Trackers live in `app/src/main/java/io/github/nindzyago/torrentodrive/trackers/`.

1. **Copy the template.** Duplicate `ExampleProvider.kt` as `YourTrackerProvider.kt` and
   rename the class.
2. **Fill in `id`, `name` and `site`.** `id` is a stable lowercase key (it is stored in the
   watch history — don't change it later); `name` is shown in the UI; `site` is the home page
   the connection check asks whether the tracker is reachable.
3. **Implement `search(query)`.** Fetch the tracker's search page and turn each result into a
   `TorrentItem`:

   | field      | what to put there                                                          |
   |------------|----------------------------------------------------------------------------|
   | `trackerId`, `tracker` | your `id` and `name`                                           |
   | `title`    | the release title as the tracker shows it                                  |
   | `size`     | human-readable size text (`"1.4 GB"`)                                       |
   | `seeds`, `peers` | integers; results are sorted by seeds                                 |
   | `link`     | a magnet link — or any id your `source()` knows how to resolve             |
   | `forum`    | optional: the tracker's section name, it improves category detection       |
   | `page`     | optional: the release page URL, used to find the poster                    |

   Run network calls on `Dispatchers.IO` with `Http.trackers` (OkHttp): it sets a browser
   User-Agent and follows the connection method chosen in settings. Jsoup is available for
   HTML.
4. **`source(item)` (optional).** The default hands `item.link` to the torrent engine as a magnet/URL.
   Override it if the tracker gives `.torrent` files only — return `TorrentSource.File(bytes)`.
5. **`details(item)` (optional).** What the release page says: poster, plot, year, genre,
   director, cast, translation… shown on the release screen. Turn the description into text
   with line breaks (`DescriptionText.of(element)` for Jsoup) and hand it to
   `DescriptionText.parse(text)`: it reads the "Label: value" lines Russian trackers use and
   cuts off MediaInfo. Return `TorrentDetails(poster, parsed.description, parsed.facts,
   parsed.ratings, added)`. Fetch the page once for both poster and text (`DetailsCache`).
   A tracker that only knows the poster can override `poster(item)` instead.
6. **Register it.** Add one line to `Trackers.all()` in `Trackers.kt`.
7. **Try it on a device:**

   ```bash
   ./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am start -n io.github.nindzyago.torrentodrive/.MainActivity --es query "some title"
   ```

### New and popular releases (optional)

The screens beside Search (Films, Series and others chosen in settings) show **popular** and **new**
releases of all trackers. `CatalogKind.of` puts a section on a screen by its title. A tracker takes part
by overriding two members of `TrackerProvider`; the app does the rest (ten distinct titles per
section, a three-hour disk cache, posters, settings):

- **`sections`** — the tracker's own sections in its own order, each a
  `TrackerSection(id, title, video)`. `title` is shown as is ("Зарубежные фильмы"); `video`
  sections are on by default, the others (games, software, books) can be switched on in
  Settings → Home screen. Leave it empty and the tracker simply has no shelves.
- **`browse(kind, sections)`** — for `Browse.New` the newest releases of each requested
  section, for `Browse.Popular` the most popular ones, as `section id → items`, best first.
  Return everything the page gives; duplicates of one title are folded by the app.
- **`refreshSections()`** (optional) — for trackers that read their section list from the
  site (RuTracker does, from the forum list on its search page).

`RutorProvider` is the simplest example: Popular is one page (`/top`), New is one page per
category. Keep the page parsing in a separate object so a unit test can feed it a saved page
(see `RutorPagesTest`).

### Trackers that need an account or sit behind Cloudflare

Do not send credentials from the app and do not try to get around bot checks. Instead, run
the tracker's traffic through a WebView session, the way `RutrackerWeb` does:

- sign-in happens on the tracker's own login page, opened full screen with the D-pad cursor
  (`requiresSignIn = true`, `isSignedIn`, `startSignIn()`, `signOut()` on your provider);
- searches load the tracker's pages in that WebView and read results with a small piece of
  JavaScript; downloads use `fetch()` inside the page, so cookies apply as in a browser;
- if Cloudflare shows a check, the WebView is brought to the front for the user.

If you need this for a second tracker, consider generalizing `RutrackerWeb` into a reusable
site session — that refactor is very welcome.

### Search and categories

`SearchQuery` strips filler words from spoken phrases ("find me the movie…") and extracts a
quality filter ("in 4K"). `Category` guesses a category from the forum name and the title.
The words for both come from the language packs (see below).

## Adding a language

A language is two files:

1. **UI strings.** Copy `app/src/main/res/values/strings.xml` (English) to
   `app/src/main/res/values-<lang>/strings.xml` and translate it, including the `plurals`.
2. **Language pack.** Copy `app/src/main/java/io/github/nindzyago/torrentodrive/lang/English.kt`
   to `lang/<Language>.kt`, set `tag` (the same code as in `values-<lang>`), `name` (in the
   language itself) and `flag` (an emoji for the language button), and translate the word lists: the commands a spoken query starts
   with, the "kind" words ("movie", "series"), how people say a video quality, and the keywords
   that mark each category in release titles. Entries are lowercase regex fragments, so a stem
   like `"мульт"` matches every word that starts with it. Register the object in
   `Languages.all` in `lang/LanguageWords.kt`.

**Settings → Language** lists every registered language. "Automatic" picks
the first of the system's preferred languages that the app has, else English.

All language packs are used for search together, whatever the UI language is: a Russian tracker has
Russian titles even when the TV is set to English.

Run `./gradlew testDebugUnitTest` and add a case for your language to
`app/src/test/.../SearchQueryTest.kt`.

## Adding a connection method

A connection method is another way to reach tracker websites; **Settings → Connection** lists
them and "Automatic" tries them in order. They live in
`app/src/main/java/io/github/nindzyago/torrentodrive/connection/`.

1. Implement `ConnectionMethod` in a new file: `id` (stable, saved in settings), `title` and
   `description` (string resources, in every language), an optional `badge`, and
   `start(context)`. `start` returns the local SOCKS5 proxy that tracker traffic should go
   through, or `null` for a direct connection; it is called on every check, so make it cheap
   once started. See `ByeDpi.kt`: it starts the byedpi core on a loopback port.
2. Add it to `ConnectionMethods.all`. Order matters: "Automatic" tries methods from the top.

Tracker requests made with `Http.trackers` and the tracker WebView follow the chosen method by
themselves; trackers need no changes.

byedpi itself is vendored unchanged in `app/src/main/cpp/byedpi` (the commit is in `COMMIT`).
To update it, copy the new sources over and check the strategy flags in `ByeDpi.kt` still parse.

## Code style

- Kotlin, Jetpack Compose for TV. Everything must be reachable with a D-pad — test with the
  remote, not only with a mouse.
- Keep the app light: it runs on boxes with 2 GB of RAM.
- Comments and commit messages in English.
- Never commit personal files (`backdrop.png`, keystores, `local.properties`).
