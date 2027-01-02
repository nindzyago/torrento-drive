package io.github.nindzyago.torrentodrive.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import io.github.nindzyago.torrentodrive.ApkInstaller
import io.github.nindzyago.torrentodrive.CatalogKind
import io.github.nindzyago.torrentodrive.CatalogSwitches
import io.github.nindzyago.torrentodrive.Favorite
import io.github.nindzyago.torrentodrive.Favorites
import io.github.nindzyago.torrentodrive.Genre
import io.github.nindzyago.torrentodrive.Progress
import io.github.nindzyago.torrentodrive.QuerySource
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.SearchHistory
import io.github.nindzyago.torrentodrive.SearchQuery
import io.github.nindzyago.torrentodrive.SectionSwitches
import io.github.nindzyago.torrentodrive.Shelves
import io.github.nindzyago.torrentodrive.Update
import io.github.nindzyago.torrentodrive.Updates
import io.github.nindzyago.torrentodrive.VoiceWarmup
import io.github.nindzyago.torrentodrive.WatchEntry
import io.github.nindzyago.torrentodrive.WatchHistory
import io.github.nindzyago.torrentodrive.WatchProgress
import io.github.nindzyago.torrentodrive.connection.Connection
import io.github.nindzyago.torrentodrive.engine.EngineException
import io.github.nindzyago.torrentodrive.engine.TorrentEngine
import io.github.nindzyago.torrentodrive.engine.TorrentFile
import io.github.nindzyago.torrentodrive.engine.TorrentStats
import io.github.nindzyago.torrentodrive.metrics.Metrics
import io.github.nindzyago.torrentodrive.trackers.Category
import io.github.nindzyago.torrentodrive.trackers.LoginRequired
import io.github.nindzyago.torrentodrive.trackers.RutrackerWeb
import io.github.nindzyago.torrentodrive.trackers.TorrentDetails
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import io.github.nindzyago.torrentodrive.trackers.TrackerProvider
import io.github.nindzyago.torrentodrive.trackers.TrackerSwitches
import io.github.nindzyago.torrentodrive.trackers.Trackers
import io.github.nindzyago.torrentodrive.wishes.Wishes
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A tracker didn't answer a search in time. */
private class TrackerSilent(message: String) : Exception(message)

private sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data object Favorites : Screen
    data object Listening : Screen
    /** Saying a wish for the app. */
    data object Wish : Screen
    data class Results(
        val query: SearchQuery,
        val items: List<TorrentItem>? = null,
        /** Errors from individual trackers: the remaining results are still shown. */
        val notes: List<String> = emptyList(),
        /** Names of the trackers being asked, for the loading state. */
        val searching: List<String> = emptyList(),
    ) : Screen
    data class Files(
        /** Where we came from: search results, or (null) the home screen's "Continue watching". */
        val from: Results?,
        val item: TorrentItem,
        val hash: String? = null,
        val files: List<TorrentFile>? = null,
        val error: String? = null,
        val stats: TorrentStats? = null,
        /** Poster from the torrent description. */
        val poster: String? = null,
        /** The torrent page's description and facts, once the tracker answered. */
        val details: TorrentDetails? = null,
        /** Opened from favourites: Back returns there. */
        val fromFavorites: Boolean = false,
    ) : Screen {
        val back: Screen get() = from ?: if (fromFavorites) Favorites else Home
    }
    /** Buffering the selected file before launching the player. */
    data class Loading(val from: Files, val file: TorrentFile, val stats: TorrentStats? = null) : Screen
    /** The built-in player; it switches episodes of [from] on its own. */
    data class Player(val from: Files, val file: TorrentFile) : Screen
}

/** Hash of the demo series (debug builds only): its files are plain URLs, no torrent involved. */
private const val DEMO_HASH = "demo"

@Composable
fun App(
    rutracker: RutrackerWeb,
    cursor: WebCursor,
    openListening: Int,
    incomingQuery: String?,
    onIncomingQueryHandled: () -> Unit,
    /** Hands a file to an external player (NOVA or the system chooser). */
    playExternal: (Uri, TorrentFile) -> Unit,
    /** Debug builds: video URLs to open as a fake series in the player. */
    demoEpisodes: List<String>? = null,
) {
    val context = LocalContext.current
    val engine = remember { TorrentEngine(context) }
    val trackers = remember { Trackers.all(rutracker) }
    val switches = remember { TrackerSwitches(context) }
    val history = remember { WatchHistory(context) }
    val progress = remember { WatchProgress(context) }
    val searches = remember { SearchHistory(context) }
    val favorites = remember { Favorites(context) }
    // the genre chosen on each screen of the catalogue, kept while the app is open
    val catalogGenres = remember { mutableStateMapOf<CatalogKind, Genre>() }
    var favoritesPlace by remember { mutableStateOf(FavoritesPlace()) }
    var favoritesDialog by remember { mutableStateOf<FavoritesDialog?>(null) }
    /** "Added to favourites" and the like, with whether it was added; gone in a moment. */
    var notice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(notice) {
        delay(2_500)
        notice = null
    }
    val warmup = remember { VoiceWarmup() }
    val sectionSwitches = remember { SectionSwitches(context) }
    val catalogSwitches = remember { CatalogSwitches(context) }
    val shelves = remember { Shelves(context, trackers, sectionSwitches, catalogSwitches) }
    /** Set when a release was opened from the catalogue: coming back puts focus on that card again. */
    var catalogReturn by remember { mutableStateOf<CatalogReturn?>(null) }
    // the home screen's pages side by side: Search, then the catalogue's screens
    val pager = rememberPagerState { catalogSwitches.on.size + 1 }
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val updates = remember { Updates(context.applicationContext) }
    var update by remember { mutableStateOf<UpdateState?>(null) }
    val challenge by rutracker.challenge
    val loginOpen by rutracker.manualLogin

    fun search(phrase: String, source: QuerySource = QuerySource.Typed) {
        val query = SearchQuery.parse(phrase)
        if (query.text.isBlank()) return
        searches.add(source, phrase)
        // trackers that need a sign-in that isn't there are not asked at all, only noted
        val plan = Trackers.searchPlan(trackers, switches::isOn)
        val signInNotes = plan.needSignIn.map { context.getString(R.string.login_required, it.name) }
        val results = Screen.Results(query, notes = signInNotes, searching = plan.ask.map { it.name })
        screen = results
        scope.launch {
            Connection.awaitReady()
            val found = coroutineScope {
                plan.ask.map { t ->
                    async {
                        // one tracker that doesn't answer must not hold back the others' results
                        t.name to runCatching {
                            withTimeoutOrNull(SEARCH_TIMEOUT) { t.search(query.text) } ?: throw TrackerSilent(context.getString(R.string.tracker_silent))
                        }.also { r ->
                            val result = when (r.exceptionOrNull()) {
                                null -> if (r.getOrThrow().isEmpty()) "empty" else "ok"
                                is TrackerSilent -> "timeout"
                                is LoginRequired -> "login"
                                else -> "error"
                            }
                            Metrics.count("tracker", "id" to t.id, "result" to result)
                        }
                    }
                }.awaitAll()
            }
            val items = found.flatMap { it.second.getOrDefault(emptyList()) }
            val outcome = when {
                items.any(query::matches) -> "found"
                found.any { it.second.isSuccess } -> "empty"
                else -> "failed"
            }
            Metrics.count("search", "source" to source.name.lowercase(), "result" to outcome)
            val notes = signInNotes + found.mapNotNull { (name, r) ->
                r.exceptionOrNull()?.let { e ->
                    if (e is LoginRequired) context.getString(R.string.login_required, name)
                    else context.getString(R.string.tracker_error, name, e.message ?: e.toString())
                }
            }
            if (screen == results) {
                screen = results.copy(items = items.filter(query::matches).sortedByDescending { it.seeds }, notes = notes)
            }
        }
    }

    fun installUpdate() {
        val u = update ?: return
        if (u.busy) return
        update = u.copy(busy = true, failed = false)
        Metrics.count("feature", "name" to "update")
        scope.launch {
            val ok = runCatching { updates.install(u.update) }.isSuccess
            update = u.copy(busy = false, failed = !ok)
        }
    }

    fun streamUrl(hash: String, file: TorrentFile): Uri =
        if (hash == DEMO_HASH) Uri.parse(file.path) else engine.streamUrl(hash, file)

    fun startPlayback(files: Screen.Files, file: TorrentFile) {
        if (files.hash == null || files.files == null) return
        screen = Screen.Player(files, file)
    }

    /** Buffers the start of the file and shows progress; the player starts on its own once the buffer is full. */
    fun load(from: Screen.Files, file: TorrentFile) {
        val hash = from.hash ?: return
        // preloading the start is useless when resuming from the middle: the player buffers from there itself
        if (progress.get(from.item, file.index)?.resumable == true) return startPlayback(from, file)
        screen = Screen.Loading(from, file)
        scope.launch {
            val preload = launch { runCatching { engine.preload(hash, file) } }
            while (preload.isActive && (screen as? Screen.Loading)?.file == file) {
                runCatching { engine.stats(hash) }.getOrNull()?.let { st ->
                    (screen as? Screen.Loading)?.takeIf { it.file == file }?.let { screen = it.copy(stats = st) }
                }
                delay(1000)
            }
            if ((screen as? Screen.Loading)?.file == file) {
                startPlayback(from, file)
            } else {
                preload.cancel()
            }
        }
    }

    /** Opens a torrent; [resumeIndex] starts that file right away (resuming from history); [retry] keeps its poster and details. */
    fun open(from: Screen.Results?, item: TorrentItem, resumeIndex: Int? = null, retry: Screen.Files? = null, favorite: Favorite? = null) {
        var files = Screen.Files(from, item, poster = favorite?.poster ?: retry?.poster, details = retry?.details, fromFavorites = favorite != null || retry?.fromFavorites == true)
        screen = files
        fun update(next: Screen.Files) {
            if ((screen as? Screen.Files)?.item == item) screen = next
            files = next
        }
        val provider = trackers.first { it.id == item.trackerId }
        fun opened(result: String) {
            val source = if (from != null) "search" else if (resumeIndex != null) "history" else "shelf"
            Metrics.count("open", "from" to source, "result" to result)
        }
        // look up the poster while the torrent opens; from history, reuse the known one
        val known = history.entries.firstOrNull { it.item.trackerId == item.trackerId && it.item.link == item.link }?.poster
        if (known != null) update(files.copy(poster = known))
        // description, facts and (if not known yet) the poster, from the torrent's page
        scope.launch {
            runCatching { provider.details(item) }.getOrNull()?.let { d -> update(files.copy(details = d, poster = files.poster ?: d.poster)) }
        }
        scope.launch {
            try {
                // opened before: no need to ask the tracker again, which may be unreachable
                val known = runCatching { engine.findByTitle(item.title) }.getOrNull()
                val hash = known ?: engine.add(provider.source(item), item.title)
                update(files.copy(hash = hash))
                val all = engine.awaitFiles(hash) { st -> scope.launch { update(files.copy(stats = st)) } }
                val videos = all.filter { it.isVideo }.sortedBy { it.path }
                update(files.copy(files = videos))
                opened(if (videos.isEmpty()) "no_video" else "ok")
                // "Continue watching": the same episode if it isn't finished, otherwise the one after it
                val resumed = resumeIndex?.let { i -> videos.indexOfFirst { it.index == i } }?.takeIf { it >= 0 }?.let { i ->
                    if (progress.get(item, videos[i].index)?.finished == true) videos.getOrNull(i + 1) ?: videos[i] else videos[i]
                }
                // only "Continue watching" starts by itself; anything else waits on the Watch button
                if (resumed != null && (screen as? Screen.Files)?.item == item) load(files, resumed)
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) opened(if (e is LoginRequired) "login" else if (e is EngineException) "engine" else "tracker")
                update(files.copy(error = e.message ?: e.toString()))
            }
        }
    }

    /** OK held on a film, or the heart on its page: into favourites; out again, or into lists once there are any. */
    fun toggleFavorite(item: TorrentItem, poster: String?) {
        val known = favorites.data[item]
        val lists = favorites.data.lists.isNotEmpty()
        when {
            known == null -> {
                favorites.change { it.add(item, poster, shelves.kindOf(item)) }
                notice = context.getString(if (lists) R.string.favorites_added_lists else R.string.favorites_added) to true
                if (poster == null) scope.launch {
                    val provider = trackers.firstOrNull { it.id == item.trackerId } ?: return@launch
                    runCatching { provider.poster(item) }.getOrNull()?.let { p -> favorites.change { it.withPoster(item, p) } }
                }
            }
            lists -> favoritesDialog = FavoritesDialog.Film(known.key)
            else -> {
                favorites.change { it.remove(item) }
                notice = context.getString(R.string.favorites_removed) to false
            }
        }
    }

    LaunchedEffect(Unit) { updates.check()?.let { update = UpdateState(it) } }
    LaunchedEffect(Unit) { Wishes.sendWaiting() }
    // new and popular shelves: from disk at once, then refreshed if older than three hours; again after a sign-in
    LaunchedEffect(rutracker.user.value) {
        Connection.awaitReady()
        shelves.refresh(switches::isOn)
    }
    // sections or trackers switched on in settings: fetch their shelves on the way back home
    var settingsVisited by remember { mutableStateOf(false) }
    LaunchedEffect(screen) {
        shelves.paused = screen is Screen.Player || screen is Screen.Loading
        if (screen == Screen.Settings) Metrics.count("feature", "name" to "settings")
        if (screen == Screen.Listening) Metrics.count("feature", "name" to "voice")
        if (screen == Screen.Settings) settingsVisited = true
        else if (screen == Screen.Home && settingsVisited) {
            settingsVisited = false
            scope.launch { shelves.refresh(switches::isOn) }
        }
    }
    LaunchedEffect(Unit) {
        Connection.load(context)
        Connection.check(context, trackers)
        val open = trackers.count { Connection.reach[it.id]?.method != null }
        Metrics.count(
            "connection",
            "method" to (Connection.active.value?.id ?: "none"),
            "trackers" to if (open == trackers.size) "all" else if (open > 0) "some" else "none",
        )
        Metrics.send()
    }
    // fetch posters one by one for older history entries that don't have one yet
    LaunchedEffect(Unit) {
        history.entries.filter { it.poster == null }.forEach { e ->
            val provider = trackers.firstOrNull { it.id == e.item.trackerId } ?: return@forEach
            runCatching { provider.poster(e.item) }.getOrNull()?.let { history.setPoster(e, it) }
        }
    }
    LaunchedEffect(incomingQuery) {
        if (incomingQuery != null) {
            search(incomingQuery, QuerySource.Voice)
            onIncomingQueryHandled()
        }
    }
    LaunchedEffect(openListening) { if (openListening > 0) screen = Screen.Listening }
    LaunchedEffect(demoEpisodes) {
        val urls = demoEpisodes ?: return@LaunchedEffect
        val item = TorrentItem("demo", "Demo", "Demo series", "", 0, 0, link = urls.first())
        val files = urls.mapIndexed { i, url -> TorrentFile(i, url, 0) }
        screen = Screen.Player(Screen.Files(null, item, hash = DEMO_HASH, files = files), files.first())
    }
    // without the permission there's no warmup, but we still try recognition
    var listenFor by remember { mutableStateOf<Screen>(Screen.Listening) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { screen = listenFor }
    fun listen(target: Screen) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            screen = target
        } else {
            listenFor = target
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BackHandler(enabled = loginOpen) { rutracker.cancelLogin() }
    BackHandler(enabled = screen != Screen.Home && !challenge && !loginOpen) {
        screen = when (val s = screen) {
            is Screen.Files -> s.back
            is Screen.Loading -> s.from
            is Screen.Player -> s.from
            else -> Screen.Home
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Palette.Accent, background = Palette.Bg, surface = Palette.Surface)) {
        Box(Modifier.fillMaxSize()) {
            // the RuTracker WebView lives beneath the UI and comes to the front only for sign-in and Cloudflare checks
            AndroidView(
                factory = { rutracker.webView.also { (it.parent as? ViewGroup)?.removeView(it) } },
                // beneath the UI it is invisible, not merely covered: a covered page keeps drawing its animations and
                // redraws the whole screen with it, dozens of times a second. Loading pages and scripts work either way
                update = { it.visibility = if (challenge || loginOpen) View.VISIBLE else View.INVISIBLE },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = if (loginOpen) 56.dp else 0.dp)
                    .zIndex(if (challenge || loginOpen) 2f else 0f),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .background(Palette.Bg)
            ) {
              val playing = screen as? Screen.Player
              if (playing != null) {
                  val from = playing.from
                  val hash = from.hash!!
                  PlayerScreen(
                      title = shortTitle(from.item.title),
                      episodes = from.files.orEmpty(),
                      start = playing.file,
                      streamUrl = { streamUrl(hash, it) },
                      savedProgress = { progress.get(from.item, it.index) },
                      onProgress = { f, p -> progress.set(from.item, f.index, p) },
                      onEpisodeStarted = { f ->
                          if (hash != DEMO_HASH) history.add(WatchEntry(from.item, f.index, f.name, System.currentTimeMillis(), from.poster))
                      },
                      preload = { f -> if (hash != DEMO_HASH) engine.preload(hash, f) },
                      stats = { if (hash != DEMO_HASH) engine.stats(hash) else null },
                      onExternal = { f ->
                          Metrics.count("feature", "name" to "external_player")
                          playExternal(streamUrl(hash, f), f)
                      },
                      onExit = { screen = from },
                  )
              } else {
              Backdrop(
                  dense = screen != Screen.Home && screen != Screen.Listening && screen != Screen.Wish,
                  shift = { if (screen == Screen.Home) -(pager.currentPage + pager.currentPageOffsetFraction) else 0f },
              )
              when (val s = screen) {
                  is Screen.Files -> PosterBackdrop(s.poster)
                  is Screen.Loading -> PosterBackdrop(s.from.poster)
                  else -> Unit
              }
              Box(Modifier.fillMaxSize().padding(horizontal = ScreenGutter, vertical = ScreenInset)) {
                when (val s = screen) {
                    Screen.Home -> HomeScreen(
                        update = update,
                        onUpdate = { installUpdate() },
                        signedIn = trackers.filter { it.requiresSignIn && it.isSignedIn }.map { it.name },
                        history = history.entries,
                        onVoice = { listen(Screen.Listening) },
                        onWish = { listen(Screen.Wish) },
                        searches = searches,
                        onSearch = { q, src -> search(q, src) },
                        unreachable = trackers.filter { switches.isOn(it) && Connection.reach[it.id]?.let { r -> r.method == null } == true }.map { it.name },
                        onSettings = { screen = Screen.Settings },
                        onFavorites = {
                            favoritesPlace = FavoritesPlace()
                            screen = Screen.Favorites
                        },
                        onResume = { e -> open(null, e.item, e.fileIndex) },
                        progressOf = { e -> progress.get(e.item, e.fileIndex) },
                        backEnabled = !loginOpen && !challenge,
                        pager = pager,
                        kinds = catalogSwitches.on,
                        catalog = CatalogView(
                            row = { kind, browse, genre -> shelves.row(kind, browse, genre, switches::isOn) },
                            genres = { kind -> shelves.genres(kind, switches::isOn) },
                            picked = catalogGenres,
                            loading = shelves.loading.value,
                            notes = trackers.filter(switches::isOn).mapNotNull { t ->
                                when {
                                    t.requiresSignIn && !t.isSignedIn -> stringResource(R.string.shelves_sign_in, t.name)
                                    shelves.errors[t.id] != null -> stringResource(R.string.shelves_error, t.name, shelves.errors[t.id]!!)
                                    else -> null
                                }
                            },
                            poster = { item -> shelves.posters[itemKey(item)] },
                            askPoster = { item -> shelves.poster(item) },
                            isFavorite = { item -> favorites.data[item] != null },
                            onFavorite = { item -> toggleFavorite(item, shelves.posters[itemKey(item)]) },
                        ),
                        catalogReturn = catalogReturn,
                        onCatalogReturnUsed = { catalogReturn = null },
                        onOpenCatalog = { item, ret ->
                            catalogReturn = ret
                            open(null, item)
                        },
                    )
                    Screen.Listening -> ListeningScreen(warmup, onResult = { search(it, QuerySource.Voice) })
                    Screen.Wish -> WishScreen(warmup, onClose = { screen = Screen.Home })
                    Screen.Settings -> SettingsScreen(
                        trackers = trackers,
                        switches = switches,
                        sectionSwitches = sectionSwitches,
                        catalogSwitches = catalogSwitches,
                        onSignOut = { t -> scope.launch { t.signOut() } },
                        update = update,
                        onUpdate = { installUpdate() },
                        onCheckUpdates = { updates.check()?.also { update = UpdateState(it) } != null },
                    )
                    Screen.Favorites -> FavoritesScreen(
                        favorites, favoritesPlace, { favoritesPlace = it },
                        onDialog = { favoritesDialog = it },
                        onOpen = { f -> open(null, f.item, favorite = f) },
                        onBack = { screen = Screen.Home },
                    )
                    is Screen.Results -> ResultsScreen(s, onOpen = { open(s, it) }, isFavorite = { favorites.data[it] != null }, onFavorite = { toggleFavorite(it, null) })
                    is Screen.Files -> ReleaseScreen(
                        Release(s.item, s.poster, s.details, s.files, s.error, s.stats),
                        watched = history.entries.firstOrNull { it.item.trackerId == s.item.trackerId && it.item.link == s.item.link },
                        progressOf = { progress.get(s.item, it.index) },
                        onPlay = { file -> load(s, file) },
                        onRetry = { open(s.from, s.item, retry = s) },
                        onBack = { screen = s.back },
                        favorite = favorites.data[s.item] != null,
                        onFavorite = { toggleFavorite(s.item, s.poster) },
                    )
                    is Screen.Loading -> LoadingScreen(s, onPlayNow = { startPlayback(s.from, s.file) })
                    is Screen.Player -> Unit
                }
              }
              }
            }
            if (loginOpen) {
                Row(
                    Modifier
                        .zIndex(3f)
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(Palette.Bg)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvIcon(Icon.Lock, Palette.Good, 14.dp)
                    Text("rutracker.org", fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Text)
                    Text(stringResource(R.string.login_bar_hint), fontSize = Type.Caption, color = Palette.Muted)
                    Spacer(Modifier.weight(1f))
                    listOf(stringResource(R.string.key_arrows), stringResource(R.string.key_ok), stringResource(R.string.key_back)).forEach {
                        Text(it, fontSize = Type.Caption, color = Palette.Muted, modifier = Modifier.border(1.dp, Palette.Line, Radius.S).padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
            notice?.let { (text, added) -> Notice(text, added, Modifier.zIndex(3f).align(Alignment.BottomCenter)) }
            favoritesDialog?.let { d -> FavoritesDialogs(d, favorites, { favoritesDialog = it }, { favoritesPlace = FavoritesPlace(it) }) }
            if (loginOpen || challenge) {
                CursorPointer(cursor, Modifier.zIndex(4f))
            }
            if (challenge) {
                Text(
                    stringResource(R.string.challenge_hint, "RuTracker"),
                    color = Palette.Text,
                    fontSize = Type.Title,
                    modifier = Modifier
                        .zIndex(3f)
                        .align(Alignment.BottomCenter)
                        .background(Color(0xCC000000))
                        .padding(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HomeScreen(
    update: UpdateState?,
    onUpdate: () -> Unit,
    signedIn: List<String>,
    unreachable: List<String>,
    history: List<WatchEntry>,
    searches: SearchHistory,
    onVoice: () -> Unit,
    onWish: () -> Unit,
    onSearch: (String, QuerySource) -> Unit,
    onSettings: () -> Unit,
    onFavorites: () -> Unit,
    onResume: (WatchEntry) -> Unit,
    progressOf: (WatchEntry) -> Progress?,
    backEnabled: Boolean,
    pager: PagerState,
    /** The catalogue's screens beside Search; with none there is no menu. */
    kinds: List<CatalogKind>,
    catalog: CatalogView,
    catalogReturn: CatalogReturn?,
    onCatalogReturnUsed: () -> Unit,
    onOpenCatalog: (TorrentItem, CatalogReturn) -> Unit,
) {
    val voiceFocus = remember { FocusRequester() }
    val updateFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    var typed by remember { mutableStateOf("") }
    var voiceFocused by remember { mutableStateOf(false) }
    val restore = remember { catalogReturn?.takeIf { it.kind in kinds } }
    var restored by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val tabFocus = remember(kinds.size) { List(kinds.size + 1) { FocusRequester() } }
    var page by remember { mutableIntStateOf(restore?.let { kinds.indexOf(it.kind) + 1 } ?: 0) }
    LaunchedEffect(page) { withContext(SteadyClock(coroutineContext[MonotonicFrameClock]!!)) { pager.animateScrollToPage(page, animationSpec = tween(350)) } }
    // the other screens are built once this one is up, and stay: building one during a slide would hold the slide up
    var allReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1_000)
        snapshotFlow { pager.isScrollInProgress }.first { !it }
        allReady = true
    }

    /** The home screen's initial state: the Search page, focus on Speak. */
    fun focusHome() {
        page = 0
        scope.launch {
            // the page may be far off and not there yet; meanwhile focus waits on its name
            if (pager.currentPage != 0) {
                runCatching { tabFocus[0].requestFocus() }
            }
            // the pager makes its pages only when it is first laid out: before that there is nothing to focus
            snapshotFlow { pager.currentPage == 0 && !pager.isScrollInProgress && pager.layoutInfo.visiblePagesInfo.isNotEmpty() }.first { it }
            runCatching { voiceFocus.requestFocus() }
        }
    }

    LaunchedEffect(Unit) {
        if (restore == null) {
            focusHome()
        } else {
            onCatalogReturnUsed()
            // the release may have left the row meanwhile: then focus goes to the screen's name
            delay(600)
            if (!restored) {
                runCatching { tabFocus[page].requestFocus() }
                restored = true
            }
        }
    }
    // Back from anywhere else on the home screen returns to the initial state; Back on the initial element exits the app
    BackHandler(enabled = backEnabled && !voiceFocused) {
        typed = ""
        focusHome()
    }

    // search history shows only while the text field or the suggestions themselves have focus, not the voice button
    var fieldFocused by remember { mutableStateOf(false) }
    var suggestionsFocused by remember { mutableStateOf(false) }
    // the app's own keyboard (the box's system one can't be told to start on its Search key)
    var keyboardOpen by remember { mutableStateOf(false) }
    var openRequest by remember { mutableIntStateOf(0) }
    var startOnSearch by remember { mutableStateOf(false) }
    // a spoken query searched again unchanged stays among the spoken ones
    var pickedSpoken by remember { mutableStateOf<String?>(null) }
    fun openKeyboard(onSearchKey: Boolean) {
        startOnSearch = onSearchKey
        keyboardOpen = true
        openRequest++
    }
    // a picked recent query goes into the field with the keyboard open on Search: OK runs it, or correct it first
    fun pick(q: String, spoken: Boolean) {
        typed = q
        pickedSpoken = q.takeIf { spoken }
        openKeyboard(onSearchKey = true)
    }
    @Composable
    fun SearchPage() {
        Box(Modifier.fillMaxSize().padding(start = ScreenGutter, end = ScreenGutter, bottom = ScreenInset)) {
            Column(Modifier.fillMaxSize()) {
                TrackerStatus(signedIn, unreachable, Modifier.align(Alignment.End).height(48.dp))
                Text(stringResource(R.string.home_title), fontSize = Type.Hero, fontWeight = FontWeight.Bold, color = Palette.Text, letterSpacing = (-0.5).sp)
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TvButton(
                        stringResource(R.string.speak), onVoice,
                        Modifier.focusRequester(voiceFocus).onFocusChanged { voiceFocused = it.isFocused },
                        primary = true, large = true, icon = Icon.Mic,
                    )
                    Spacer(Modifier.width(12.dp))
                    SearchField(
                        typed, stringResource(R.string.search_hint),
                        editing = keyboardOpen,
                        onOpen = { openKeyboard(onSearchKey = typed.isNotBlank()) },
                        modifier = Modifier
                            .width(345.dp)
                            .focusRequester(fieldFocus)
                            .onFocusChanged {
                                fieldFocused = it.hasFocus
                                if (it.hasFocus) keyboardOpen = false
                            }
                            // Right goes up to the header buttons, not to a search suggestion that happens to stick out below
                            .focusProperties { right = if (update != null) updateFocus else settingsFocus },
                    )
                }
                if (!keyboardOpen && (fieldFocused || suggestionsFocused)) {
                    Column(Modifier.onFocusChanged { suggestionsFocused = it.hasFocus }) {
                        RecentQueries(stringResource(R.string.recent_typed), Icon.Search, searches.typed) { pick(it, spoken = false) }
                        RecentQueries(stringResource(R.string.recent_spoken), Icon.Mic, searches.voice) { pick(it, spoken = true) }
                    }
                }
                Spacer(Modifier.weight(1f))
                ContinuePanel(empty = history.isEmpty()) { firstCard ->
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 6.dp, start = 4.dp, end = ScreenGutter)) {
                        itemsIndexed(history, key = { _, e -> "${e.item.trackerId}:${e.item.link}" }) { i, e ->
                            HistoryCard(e, progressOf(e), if (i == 0) Modifier.focusRequester(firstCard) else Modifier, onClick = { onResume(e) })
                        }
                    }
                }
            }
            if (keyboardOpen) {
                TvKeyboard(
                    typed, { typed = it },
                    onSearch = { onSearch(typed, if (typed == pickedSpoken) QuerySource.Voice else QuerySource.Typed) },
                    onClose = { runCatching { fieldFocus.requestFocus() } },
                    onLeaveUp = { runCatching { fieldFocus.requestFocus() } },
                    openRequest = openRequest,
                    startOnSearch = startOnSearch,
                    onBlur = { keyboardOpen = false },
                    // over the shelves, like a system keyboard, so nothing below moves when it opens
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .width(720.dp)
                        .zIndex(2f),
                )
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Logo(36.dp)
            Box(Modifier.weight(1f).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                if (kinds.isNotEmpty()) ScreenTabs(listOf(stringResource(R.string.tab_search)) + kinds.map { stringResource(it.title) }, { page }, tabFocus) { page = it }
            }
            if (update != null) {
                val label = when {
                    update.busy -> stringResource(R.string.update_downloading)
                    update.failed -> stringResource(R.string.update_failed)
                    else -> stringResource(R.string.update_available, update.update.version)
                }
                TvButton(label, onUpdate, Modifier.focusRequester(updateFocus), icon = Icon.Download)
                Spacer(Modifier.width(12.dp))
            }
            TvIconButton(Icon.HeartOutline, stringResource(R.string.favorites), onFavorites)
            Spacer(Modifier.width(12.dp))
            if (Wishes.available) {
                TvIconButton(Icon.Bulb, stringResource(R.string.wish), onWish)
                Spacer(Modifier.width(12.dp))
            }
            TvIconButton(Icon.Gear, stringResource(R.string.settings), onSettings, Modifier.focusRequester(settingsFocus))
        }
        HorizontalPager(
            pager,
            // pages run from edge to edge of the screen, past the content's insets
            Modifier.weight(1f).bleed(ScreenGutter, ScreenInset),
            userScrollEnabled = false,
            beyondViewportPageCount = if (allReady) kinds.size else minOf(1, kinds.size),
        ) { index ->
            Box(
                Modifier
                    .fillMaxSize()
                    // the neighbours are there too, just off the screen: focus must not wander into them
                    .focusProperties {
                        enter = { if (index != page) FocusRequester.Cancel else if (index == 0 && it == FocusDirection.Down) voiceFocus else FocusRequester.Default }
                        // Up goes to the screen's name, not to whichever header button is nearest
                        exit = {
                            when {
                                it == FocusDirection.Up && kinds.isNotEmpty() -> tabFocus[page]
                                index > 0 && (it == FocusDirection.Left || it == FocusDirection.Right) -> FocusRequester.Cancel
                                else -> FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup(),
            ) {
                val kind = kinds.getOrNull(index - 1)
                if (kind != null) {
                    CatalogPage(kind, catalog, restore?.takeIf { it.kind == kind && !restored }, onRestored = { restored = true }, onOpen = onOpenCatalog)
                } else if (index == 0) {
                    SearchPage()
                }
            }
        }
    }
}

/** Which trackers are signed in and which don't open. */
@Composable
private fun TrackerStatus(signedIn: List<String>, unreachable: List<String>, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (signedIn.isNotEmpty()) {
            Box(Modifier.size(6.dp).background(Palette.Good, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(signedIn.joinToString(" · "), fontSize = Type.Caption, color = Palette.Muted)
        }
        if (unreachable.isNotEmpty()) {
            Spacer(Modifier.width(16.dp))
            Box(Modifier.size(6.dp).background(Palette.Warn, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.trackers_unreachable, unreachable.joinToString(", ")), fontSize = Type.Caption, color = Palette.Warn)
        }
    }
}

/**
 * Time for an animation that must be seen whole: a frame that took long counts as a short one,
 * so the movement goes on from where it was instead of jumping to where it would have been.
 */
private class SteadyClock(private val base: MonotonicFrameClock) : MonotonicFrameClock {
    private var last = 0L
    private var now = 0L

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = base.withFrameNanos { t ->
        now += if (last == 0L) t else (t - last).coerceIn(0L, LONGEST_STEP)
        last = t
        onFrame(now)
    }

    private companion object {
        const val LONGEST_STEP = 34_000_000L
    }
}

/** Lets the content run past its parent's insets: [sides] to the left and right, [bottom] below. */
internal fun Modifier.bleed(sides: Dp, bottom: Dp) = layout { measurable, constraints ->
    val x = sides.roundToPx()
    val y = bottom.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth + 2 * x, constraints.maxHeight + y))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-x, 0) }
}

/** Longest wait for one tracker's search results. */
private const val SEARCH_TIMEOUT = 45_000L

/** A newer release found on GitHub and where its installation stands. */
internal data class UpdateState(val update: Update, val busy: Boolean = false, val failed: Boolean = false)

/** A row of recent queries: label on the left, then suggestion buttons; pressing one puts it into the search field. */
@Composable
private fun RecentQueries(label: String, icon: Icon, queries: List<String>, onPick: (String) -> Unit) {
    if (queries.isEmpty()) return
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        TvIcon(icon, Palette.Muted, 12.dp)
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = Type.Caption, color = Palette.Muted, modifier = Modifier.width(62.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(ButtonGap), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 6.dp)) {
            items(queries, key = { it }) { q -> TvButton(q, { onPick(q) }) }
        }
    }
}

@Composable
private fun HistoryCard(e: WatchEntry, progress: Progress?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TvCard(onClick, modifier.width(202.dp)) {
        PosterImage(e.poster, shortTitle(e.item.title), 34.sp, Modifier.fillMaxWidth().height(90.dp), card = DpSize(202.dp, 90.dp))
        if (progress != null) ProgressLine(progress)
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(shortTitle(e.item.title), fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text("${e.fileName} · ${ago(e.watchedAt)}", fontSize = Type.Caption, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Thin bar showing how much of an episode was watched. */
@Composable
internal fun ProgressLine(progress: Progress, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).background(Palette.Glass)) {
        Box(Modifier.fillMaxWidth(if (progress.finished) 1f else progress.fraction).height(3.dp).background(Palette.Accent))
    }
}

/** "Title / Original Title (Director…) [2010, …]" → "Title": cards need a short title. */
internal fun shortTitle(title: String): String =
    title.substringBefore(" / ").substringBefore(" (").substringBefore(" [").trim().ifEmpty { title }

/** Quality parsed from the torrent title, for the colored badge. */
internal fun qualityOf(title: String): Pair<String, Color>? = when {
    Regex("2160|\\b4k\\b|uhd", RegexOption.IGNORE_CASE).containsMatchIn(title) -> "2160p" to Palette.Warn
    title.contains("1080") -> "1080p" to Palette.Good
    title.contains("720") -> "720p" to Palette.Muted
    else -> null
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ResultsScreen(s: Screen.Results, onOpen: (TorrentItem) -> Unit, isFavorite: (TorrentItem) -> Boolean, onFavorite: (TorrentItem) -> Unit) {
    val items = s.items.orEmpty()
    var category by remember(s.items) { mutableStateOf<Category?>(null) }
    val counts = remember(s.items) { items.groupingBy { it.category }.eachCount().toList().sortedByDescending { it.second } }
    val shown = if (category == null) items else items.filter { it.category == category }
    val trackers = remember(s.items) { items.map { it.tracker }.distinct().joinToString(", ") }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(s.query.label, fontSize = Type.Headline, fontWeight = FontWeight.Bold, color = Palette.Text)
            Spacer(Modifier.width(12.dp))
            Text(
                when {
                    s.items == null && s.searching.isNotEmpty() -> stringResource(R.string.searching_trackers, s.searching.joinToString(", "))
                    s.items == null -> stringResource(R.string.searching)
                    items.isEmpty() -> stringResource(R.string.nothing_found)
                    else -> pluralStringResource(R.plurals.results_count, items.size, items.size) + " · $trackers"
                },
                fontSize = Type.Caption,
                color = Palette.Muted,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        s.notes.forEach { Text(it, fontSize = Type.Caption, color = Palette.Warn) }
        // one requester per chip: Up from the list lands on the selected chip, not the geometrically nearest one
        val allChip = remember(s.items) { FocusRequester() }
        val chipFocus = remember(s.items) { counts.associate { it.first to FocusRequester() } }
        val selectedChip = category?.let { chipFocus[it] } ?: allChip
        val hasChips = counts.size > 1
        if (hasChips) {
            Spacer(Modifier.height(12.dp))
            // moving along the chips only moves focus; the filter changes on OK, and the selected chip keeps its look
            Row(
                Modifier
                    .focusProperties { enter = { selectedChip } }
                    .focusGroup()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGap),
            ) {
                TvButton(stringResource(R.string.all_count, items.size), { category = null }, Modifier.focusRequester(allChip), selected = category == null)
                counts.forEach { (c, n) ->
                    TvButton("${stringResource(c.label)} · $n", { category = c }, Modifier.focusRequester(chipFocus.getValue(c)), selected = category == c)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(s.items) { if (items.isNotEmpty()) runCatching { firstFocus.requestFocus() } }
        if (s.items == null) {
            SearchingPlaceholders()
            return@Column
        }
        LazyColumn(
            Modifier
                .focusProperties { exit = { if (it == FocusDirection.Up && hasChips) selectedChip else FocusRequester.Default } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp),
        ) {
            items(shown, key = { "${it.trackerId}:${it.link}" }) { item ->
                ResultCard(item, isFavorite(item), onClick = { onOpen(item) }, onLongClick = { onFavorite(item) }, modifier = if (item === shown.first()) Modifier.focusRequester(firstFocus) else Modifier)
            }
        }
    }
}

/**
 * The results screen while trackers are being asked: rows the shape of [ResultCard], so the screen looks like what
 * is coming, and the first one takes focus so the remote has somewhere to be. OK on them does nothing.
 */
@Composable
private fun SearchingPlaceholders() {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val description = stringResource(R.string.searching)
    Column(Modifier.padding(vertical = 8.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0.72f, 0.56f, 0.64f, 0.48f, 0.6f).forEachIndexed { i, width ->
            TvCard(
                onClick = {},
                modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                    .fillMaxWidth()
                    .semantics { contentDescription = description },
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        PlaceholderBar(Modifier.fillMaxWidth(width).height(16.dp))
                        Spacer(Modifier.height(8.dp))
                        PlaceholderBar(Modifier.width(160.dp).height(12.dp))
                    }
                    Spacer(Modifier.width(20.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        PlaceholderBar(Modifier.width(32.dp).height(20.dp))
                        Spacer(Modifier.height(4.dp))
                        PlaceholderBar(Modifier.width(40.dp).height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceholderBar(modifier: Modifier) {
    Box(modifier.background(Palette.Glass, Radius.S))
}

@Composable
private fun ResultCard(item: TorrentItem, favorite: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    TvCard(onClick, modifier.fillMaxWidth(), onLongClick) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    qualityOf(item.title)?.let { (q, c) -> Tag(q, c) }
                    Tag(stringResource(item.category.label))
                    Text("${trackerSize(item.size)} · ${item.tracker}", fontSize = Type.Caption, color = Palette.Muted)
                }
            }
            Spacer(Modifier.width(20.dp))
            if (favorite) {
                TvIcon(Icon.Heart, Palette.Accent, 18.dp)
                Spacer(Modifier.width(20.dp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${item.seeds}", fontSize = Type.Title, fontWeight = FontWeight.ExtraBold, color = seedColor(item.seeds))
                Text(pluralStringResource(R.plurals.seeds_label, item.seeds), fontSize = Type.Caption, color = Palette.Muted)
            }
        }
    }
}

@Composable
private fun LoadingScreen(s: Screen.Loading, onPlayNow: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Text(shortTitle(s.from.item.title), fontSize = Type.Caption, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Text(s.file.name, fontSize = Type.Display, fontWeight = FontWeight.ExtraBold, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(700.dp))
        Spacer(Modifier.height(28.dp))
        val st = s.stats
        val progress = if (st != null && st.preloadSize > 0) (st.preloaded.toFloat() / st.preloadSize).coerceIn(0f, 1f) else 0f
        Row(Modifier.width(570.dp)) {
            Text(stringResource(R.string.preparing), fontSize = Type.Caption, color = Palette.Text)
            Spacer(Modifier.weight(1f))
            Text(
                if (st != null && st.preloadSize > 0) stringResource(R.string.buffer_of, formatSize(st.preloaded), formatSize(st.preloadSize)) else stringResource(R.string.connecting),
                fontSize = Type.Caption,
                color = Palette.Muted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.width(570.dp).height(6.dp).background(Palette.Glass, Radius.S)) {
            Box(Modifier.fillMaxWidth(progress).height(6.dp).background(Palette.Accent, Radius.S))
        }
        Spacer(Modifier.height(20.dp))
        st?.let { StatsBlock(it) }
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvButton(stringResource(R.string.watch_now), onPlayNow, Modifier.focusRequester(focus), primary = true, large = true, icon = Icon.Play)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.player_auto), fontSize = Type.Caption, color = Palette.Muted)
        }
    }
}

@Composable
private fun StatsBlock(st: TorrentStats) {
    Row(horizontalArrangement = Arrangement.spacedBy(44.dp)) {
        Stat("${st.seeders}", pluralStringResource(R.plurals.seeds_label, st.seeders), seedColor(st.seeders))
        Stat("${st.activePeers} / ${st.totalPeers}", stringResource(R.string.peers_label))
        Stat(formatSpeed(st.speedBytes), stringResource(R.string.speed_label))
    }
    if (st.seeders == 0) {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.no_seeds), fontSize = Type.Caption, color = Palette.Accent)
    }
}

@Composable
private fun Stat(value: String, label: String, color: Color = Palette.Text) {
    Column {
        Text(value, fontSize = Type.Headline, fontWeight = FontWeight.ExtraBold, color = color)
        Text(label, fontSize = Type.Caption, color = Palette.Muted)
    }
}

@Composable
private fun ago(ts: Long): String {
    val minutes = ((System.currentTimeMillis() - ts) / 60_000).toInt()
    return when {
        minutes < 1 -> stringResource(R.string.just_now)
        minutes < 60 -> stringResource(R.string.minutes_ago, minutes)
        minutes < 24 * 60 -> stringResource(R.string.hours_ago, minutes / 60)
        minutes < 48 * 60 -> stringResource(R.string.yesterday)
        else -> stringResource(R.string.days_ago, minutes / (24 * 60))
    }
}

@Composable
internal fun formatSpeed(bytesPerSec: Long): String =
    if (bytesPerSec >= 1L shl 20) stringResource(R.string.speed_mb, bytesPerSec / (1L shl 20).toDouble())
    else stringResource(R.string.speed_kb, (bytesPerSec / 1024).toInt())

@Composable
internal fun formatSize(bytes: Long): String =
    if (bytes >= 1L shl 30) stringResource(R.string.size_gb, bytes / (1L shl 30).toDouble())
    else stringResource(R.string.size_mb, (bytes / (1L shl 20)).toInt())
