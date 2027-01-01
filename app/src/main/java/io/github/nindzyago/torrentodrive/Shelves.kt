package io.github.nindzyago.torrentodrive

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import io.github.nindzyago.torrentodrive.trackers.Browse
import io.github.nindzyago.torrentodrive.trackers.Fact
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import io.github.nindzyago.torrentodrive.trackers.TrackerProvider
import io.github.nindzyago.torrentodrive.trackers.TrackerSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** What one tracker gave for one kind of shelf, and when. */
data class ShelfBatch(val at: Long, val sections: Map<String, List<TorrentItem>>)

/** Shelves kept on disk, one file per tracker and kind, so the panel shows the last lists right away. */
class ShelfCache(private val dir: File) {
    private fun file(trackerId: String, kind: Browse) = File(dir, "$trackerId-${kind.name.lowercase()}.txt")

    fun read(trackerId: String, kind: Browse): ShelfBatch? =
        runCatching { decode(file(trackerId, kind).readText()) }.getOrNull()

    fun write(trackerId: String, kind: Browse, batch: ShelfBatch) {
        dir.mkdirs()
        val target = file(trackerId, kind)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(encode(batch))
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    companion object {
        private const val VERSION = "shelves 2"

        /** Kept 10 releases a section: still shown, but fetched again at once. */
        private const val SHORT = "shelves 1"

        /** Line format: header, "at", then "#<section id>" lines each followed by its items, one per line, tab-separated. */
        fun encode(batch: ShelfBatch): String = buildString {
            appendLine(VERSION)
            appendLine(batch.at)
            batch.sections.forEach { (id, items) ->
                appendLine("#" + esc(id))
                items.forEach { i ->
                    appendLine(listOf(i.trackerId, i.tracker, i.title, i.size, i.seeds.toString(), i.peers.toString(), i.link, i.forum, i.page).joinToString("\t") { esc(it) })
                }
            }
        }

        /** Returns null for anything that isn't a file we wrote; a damaged item line is skipped. */
        fun decode(text: String): ShelfBatch? {
            val lines = text.lines()
            if (lines.firstOrNull() != VERSION && lines.firstOrNull() != SHORT) return null
            val at = (lines.getOrNull(1)?.toLongOrNull() ?: return null).let { if (lines.first() == SHORT) 0 else it }
            val sections = linkedMapOf<String, MutableList<TorrentItem>>()
            var current: MutableList<TorrentItem>? = null
            for (line in lines.drop(2)) {
                if (line.isEmpty()) continue
                if (line.startsWith("#")) {
                    current = sections.getOrPut(unesc(line.substring(1))) { mutableListOf() }
                    continue
                }
                val f = line.split("\t").map(::unesc)
                if (f.size != 9 || current == null) continue
                current += TorrentItem(f[0], f[1], f[2], f[3], f[4].toIntOrNull() ?: 0, f[5].toIntOrNull() ?: 0, f[6], f[7], f[8])
            }
            return ShelfBatch(at, sections)
        }

        /** Posters keep at most this many entries (the newest), so the file doesn't grow forever. */
        const val MAX_POSTERS = 600

        fun encodePosters(posters: Map<String, String>): String =
            posters.entries.toList().takeLast(MAX_POSTERS).joinToString("") { (k, v) -> esc(k) + "\t" + esc(v) + "\n" }

        fun decodePosters(text: String): Map<String, String> =
            text.lines().mapNotNull { line -> line.split("\t").takeIf { it.size == 2 }?.let { unesc(it[0]) to unesc(it[1]) } }
                .filter { it.second.startsWith("http") }.toMap(LinkedHashMap())

        private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")

        private fun unesc(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    out.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] })
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }
    }
}

object ShelfRules {
    /** How many releases of one section go into a row. */
    const val SIZE = 10

    /** How many are kept of each section: a row of one genre picks from all of them. */
    const val POOL = 50

    /** A shelf list is fetched again once it is older than this. */
    const val TTL_MS = 3 * 60 * 60 * 1000L

    /** The same film in five qualities is one card: keep the first (best) release of each title. */
    fun pick(items: List<TorrentItem>): List<TorrentItem> =
        items.distinctBy { titleKey(it.title) }.take(POOL)

    fun titleKey(title: String): String =
        title.substringBefore(" / ").substringBefore(" (").substringBefore(" [").substringBefore(" | ")
            .lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().ifEmpty { title }

    fun isFresh(batch: ShelfBatch?, now: Long): Boolean = batch != null && now - batch.at in 0 until TTL_MS

    /**
     * Shelves of one tracker and kind: the cached ones while they are fresh, otherwise fetched again.
     * While the cache is fresh only sections it has never asked for (just switched on) are fetched.
     * A failed fetch keeps the old lists (and rethrows, so the caller can note it); a section that came back
     * empty keeps its cached list.
     */
    suspend fun load(
        cache: ShelfCache,
        tracker: TrackerProvider,
        kind: Browse,
        sections: List<TrackerSection>,
        now: Long,
        force: Boolean = false,
    ): ShelfBatch {
        val cached = withContext(Dispatchers.IO) { cache.read(tracker.id, kind) }
        val fresh = !force && isFresh(cached, now)
        val wanted = if (fresh) sections.filter { it.id !in cached!!.sections } else sections
        if (wanted.isEmpty()) return cached ?: ShelfBatch(now, emptyMap())
        val fetched = tracker.browse(kind, wanted).mapValues { pick(it.value) }
        val old = cached?.sections.orEmpty()
        // once stale, sections not asked for now are dropped: switched on again, they must not pass for fresh
        val merged = (if (fresh) old else emptyMap()) + wanted.associate { s -> s.id to (fetched[s.id]?.takeIf { it.isNotEmpty() } ?: old[s.id].orEmpty()) }
        val batch = ShelfBatch(if (fresh) cached!!.at else now, merged)
        withContext(Dispatchers.IO) { cache.write(tracker.id, kind, batch) }
        return batch
    }
}

/** Sections the user switched on or off in settings; untouched ones follow [TrackerSection.video]. */
class SectionSwitches(context: Context) {
    private val prefs = context.getSharedPreferences("sections", Context.MODE_PRIVATE)
    private val flipped = mutableStateOf(prefs.getStringSet(KEY, emptySet()).orEmpty())

    private fun key(tracker: TrackerProvider, section: TrackerSection) = "${tracker.id}:${section.id}"

    fun isOn(tracker: TrackerProvider, section: TrackerSection) = section.video != (key(tracker, section) in flipped.value)

    fun toggle(tracker: TrackerProvider, section: TrackerSection) {
        val k = key(tracker, section)
        flipped.value = if (k in flipped.value) flipped.value - k else flipped.value + k
        prefs.edit().putStringSet(KEY, flipped.value).apply()
    }

    private companion object {
        const val KEY = "flipped"
    }
}

/** The catalogue's new and popular releases of every tracker, loaded once per app start (TTL in [ShelfRules]). */
class Shelves(
    context: Context,
    private val trackers: List<TrackerProvider>,
    private val switches: SectionSwitches,
    private val catalog: CatalogSwitches,
) {
    private val cache = ShelfCache(File(context.filesDir, "shelves"))
    private val batches = mutableStateMapOf<Pair<String, Browse>, ShelfBatch>()

    /** Per tracker: why its shelves could not be refreshed (the old ones are still shown). */
    val errors = mutableStateMapOf<String, String>()

    /** true while some tracker's shelves are being fetched. */
    val loading = mutableStateOf(false)

    /** Poster URLs found so far, by "<tracker>:<link>"; only cards that were on screen ask for one. Kept on disk. */
    val posters = mutableStateMapOf<String, String>()
    private val posterFile = File(context.filesDir, "shelves/posters.txt")
    private val askedPosters = mutableSetOf<String>()

    /**
     * Ask the tracker for a card's poster. The lookup runs in the app's scope, not the card's: on RuTracker it waits
     * behind the shelf pages, and a card that scrolled away or a tab switch must not cancel it (and mark it as asked).
     * A failed lookup may be asked again; "no poster" is remembered.
     */
    fun poster(item: TorrentItem) {
        val key = "${item.trackerId}:${item.link}"
        if (key in posters || !askedPosters.add(key)) return
        val tracker = trackers.firstOrNull { it.id == item.trackerId } ?: return
        scope.launch {
            try {
                tracker.poster(item)?.let {
                    posters[key] = it
                    savePostersSoon()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                askedPosters.remove(key)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    init {
        runCatching { posters.putAll(ShelfCache.decodePosters(posterFile.readText())) }
    }

    private var savingPosters = false

    /** Posters are found in bursts, one per card scrolled to: one write for all of a burst. */
    private suspend fun savePostersSoon() {
        if (savingPosters) return
        savingPosters = true
        delay(2_000)
        savingPosters = false
        savePosters()
    }

    private suspend fun savePosters() {
        val found = posters.toMap()
        withContext(Dispatchers.IO) {
            val text = ShelfCache.encodePosters(found)
            posterFile.parentFile?.mkdirs()
            val tmp = File(posterFile.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(posterFile)) { posterFile.delete(); tmp.renameTo(posterFile) }
        }
    }

    /** A row of the catalogue: the sections of [kind] of all trackers that are on, put together. */
    fun row(kind: CatalogKind, browse: Browse, genre: Genre?, isOn: (TrackerProvider) -> Boolean): List<TorrentItem> =
        CatalogRules.merge(browse, pool(kind, browse, isOn).map { s -> if (genre == null) s.take(ShelfRules.SIZE) else s.filter { genre in genresOf(it) } })

    /** Everything kept of [kind], by section. */
    private fun pool(kind: CatalogKind, browse: Browse, isOn: (TrackerProvider) -> Boolean): List<List<TorrentItem>> =
        trackers.filter(isOn).flatMap { t ->
            val batch = batches[t.id to browse] ?: return@flatMap emptyList()
            t.sections.filter { switches.isOn(t, it) && CatalogKind.of(it) == kind }.mapNotNull { batch.sections[it.id] }
        }

    /** The genres [kind] can be narrowed to. */
    fun genres(kind: CatalogKind, isOn: (TrackerProvider) -> Boolean): List<Genre> =
        GenreRules.offered(Browse.entries.flatMap { pool(kind, it, isOn).flatten() }, ::genresOf)

    /** Genres read from release pages, by film: every release of it on every tracker shares them. Kept on disk. */
    private val found = mutableStateOf(emptyMap<String, Set<Genre>>())
    private val genreFile = File(context.filesDir, "shelves/genres.txt")

    /** What a title says by itself, worked out once: the film it is and the genres in it. */
    private val titles = HashMap<String, Pair<String, Set<Genre>>>()

    private fun read(item: TorrentItem) = titles.getOrPut(item.title) { FavoritesData.keyOf(item) to Genre.inTitle(item.title) }

    private fun genresOf(item: TorrentItem): Set<Genre> = read(item).let { (film, own) -> own.ifEmpty { found.value[film].orEmpty() } }

    /** true while a film is playing: looking up genres waits. */
    var paused = false
    private var lookingUp: Job? = null

    /**
     * Genres of the films whose titles don't tell, from their pages, one at a time and unhurried: nobody is waiting for them.
     * Only on trackers that answer plain requests; RuTracker names genres in titles, and its pages go through the one WebView.
     */
    private fun lookUpGenres(isOn: (TrackerProvider) -> Boolean) {
        lookingUp?.cancel()
        lookingUp = scope.launch {
            if (found.value.isEmpty()) found.value = withContext(Dispatchers.IO) { runCatching { GenreRules.decode(genreFile.readText()) }.getOrDefault(emptyMap()) }
            val plain = trackers.filter { !it.requiresSignIn }.associateBy { it.id }
            val named = catalog.on.flatMap { kind -> Browse.entries.flatMap { pool(kind, it, isOn).flatten() } }
            // another tracker's title may name the genres of a film whose own doesn't
            val news = LinkedHashMap<String, Set<Genre>>()
            named.forEach { i -> read(i).let { (film, own) -> if (own.isNotEmpty() && film !in found.value) news[film] = own } }
            var failures = 0
            for (item in named) {
                val film = read(item).first
                val tracker = plain[item.trackerId]
                if (tracker == null || read(item).second.isNotEmpty() || film in found.value || film in news) continue
                while (paused) delay(5_000)
                try {
                    tracker.details(item)?.let { news[film] = Genre.of(it.facts[Fact.Genre].orEmpty()) }
                    failures = 0
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (++failures == 3) break
                }
                // a few at a time: each publishing goes over the open screen's rows again
                if (news.size >= 15) publish(news)
                delay(500)
            }
            publish(news)
        }
    }

    private suspend fun publish(news: MutableMap<String, Set<Genre>>) {
        if (news.isEmpty()) return
        val all = (found.value + news).entries.toList().takeLast(GenreRules.MAX).associate { it.key to it.value }
        news.clear()
        found.value = all
        withContext(Dispatchers.IO) {
            genreFile.parentFile?.mkdirs()
            val tmp = File(genreFile.path + ".tmp")
            tmp.writeText(GenreRules.encode(all))
            if (!tmp.renameTo(genreFile)) { genreFile.delete(); tmp.renameTo(genreFile) }
        }
    }

    /** What the catalogue has this release under, if it is there. */
    fun kindOf(item: TorrentItem): CatalogKind? {
        val t = trackers.firstOrNull { it.id == item.trackerId } ?: return null
        val rows = Browse.entries.mapNotNull { batches[t.id to it]?.sections }
        return t.sections.firstOrNull { s -> rows.any { row -> row[s.id].orEmpty().any { it.link == item.link } } }?.let { CatalogKind.of(it) }
    }

    /** Shows what is on disk, then refreshes what is stale. Trackers that run through a WebView go last. */
    private val refreshing = Mutex()

    suspend fun refresh(isOn: (TrackerProvider) -> Boolean, force: Boolean = false) = refreshing.withLock { refreshLocked(isOn, force) }

    private suspend fun refreshLocked(isOn: (TrackerProvider) -> Boolean, force: Boolean) {
        trackers.forEach { t -> Browse.entries.forEach { k -> withContext(Dispatchers.IO) { cache.read(t.id, k) }?.let { batches[t.id to k] = it } } }
        if (catalog.on.isEmpty()) return
        loading.value = true
        try {
            for (t in trackers.sortedBy { it.requiresSignIn }) {
                if (!isOn(t) || (t.requiresSignIn && !t.isSignedIn)) continue
                try {
                    if (t.sections.isEmpty() || Browse.entries.any { !ShelfRules.isFresh(batches[t.id to it], System.currentTimeMillis()) }) {
                        t.refreshSections()
                    }
                    val on = t.sections.filter { switches.isOn(t, it) && catalog.isOn(CatalogKind.of(it)) }
                    for (k in Browse.entries) batches[t.id to k] = ShelfRules.load(cache, t, k, on, System.currentTimeMillis(), force)
                    errors.remove(t.id)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    errors[t.id] = e.message ?: e.toString()
                }
            }
        } finally {
            loading.value = false
        }
        lookUpGenres(isOn)
    }
}
