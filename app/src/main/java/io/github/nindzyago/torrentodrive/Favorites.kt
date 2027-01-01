package io.github.nindzyago.torrentodrive

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import org.json.JSONArray
import org.json.JSONObject

/** A film kept in favourites, with the release it was added from. [section]: what the catalogue had it under, if it came from there. */
data class Favorite(val item: TorrentItem, val poster: String? = null, val lists: Set<String> = emptySet(), val section: CatalogKind? = null) {
    val key: String get() = FavoritesData.keyOf(item)

    /** Film, series…: known from the catalogue, otherwise read from the release's forum and title. */
    val kind: CatalogKind get() = section ?: CatalogKind.of(item)
}

/**
 * Favourites, newest first, and the user's own lists of them. Lists are optional: a film is in favourites
 * by itself and in any number of lists besides.
 */
data class FavoritesData(val films: List<Favorite> = emptyList(), val lists: List<String> = emptyList()) {
    private val byKey = films.associateBy { it.key }
    private val byKind by lazy { films.groupBy { it.kind } }

    /** The kinds to tell apart, in the catalogue's order; none while everything is of one kind. */
    val kinds: List<CatalogKind> get() = CatalogKind.entries.filter { it in byKind }.takeIf { it.size > 1 }.orEmpty()

    fun ofKind(kind: CatalogKind): List<Favorite> = byKind[kind].orEmpty()

    operator fun get(item: TorrentItem): Favorite? = byKey[keyOf(item)]

    fun inList(list: String?): List<Favorite> = if (list == null) films else films.filter { list in it.lists }

    fun add(item: TorrentItem, poster: String?, section: CatalogKind? = null) =
        if (this[item] != null) this else copy(films = listOf(Favorite(item, poster, section = section)) + films)

    fun remove(item: TorrentItem) = copy(films = films.filter { it.key != keyOf(item) })

    fun withPoster(item: TorrentItem, poster: String) = edit(item) { it.copy(poster = poster) }

    fun toggle(item: TorrentItem, list: String) = edit(item) { it.copy(lists = if (list in it.lists) it.lists - list else it.lists + list) }

    /** A name already taken (in any letter case) makes no second list: see [listNamed]. */
    fun addList(name: String) = if (cleanName(name).isEmpty() || listNamed(name) != null) this else copy(lists = lists + cleanName(name))

    fun listNamed(name: String): String? = lists.firstOrNull { it.equals(cleanName(name), ignoreCase = true) }

    fun renameList(old: String, name: String): FavoritesData {
        val new = cleanName(name)
        if (new.isEmpty() || old !in lists || listNamed(new).let { it != null && it != old }) return this
        return copy(
            films = films.map { f -> if (old in f.lists) f.copy(lists = f.lists - old + new) else f },
            lists = lists.map { if (it == old) new else it },
        )
    }

    /** The films of a deleted list stay in favourites. */
    fun deleteList(name: String) = copy(films = films.map { it.copy(lists = it.lists - name) }, lists = lists - name)

    private fun edit(item: TorrentItem, change: (Favorite) -> Favorite) =
        copy(films = films.map { if (it.key == keyOf(item)) change(it) else it })

    fun encode(): String = JSONObject()
        .put("lists", JSONArray(lists))
        .put("films", JSONArray(films.map { f ->
            val i = f.item
            JSONObject().put("trackerId", i.trackerId).put("tracker", i.tracker).put("title", i.title).put("size", i.size)
                .put("seeds", i.seeds).put("peers", i.peers).put("link", i.link).put("forum", i.forum).put("page", i.page)
                .put("poster", f.poster.orEmpty()).put("lists", JSONArray(f.lists.toList())).put("section", f.section?.name.orEmpty())
        }))
        .toString()

    companion object {
        private val year = Regex("(?<!\\d)(?:19|20)\\d{2}(?!\\d)")

        /**
         * The film, not the release: the same film in another quality or on another tracker is the same favourite.
         * The year tells apart films of one name.
         */
        fun keyOf(item: TorrentItem): String = ShelfRules.titleKey(item.title) + "|" + year.findAll(item.title).lastOrNull()?.value.orEmpty()

        fun cleanName(name: String): String = name.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }

        fun decode(text: String): FavoritesData = runCatching {
            val o = JSONObject(text)
            val films = o.getJSONArray("films")
            fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
            FavoritesData(
                (0 until films.length()).map { films.getJSONObject(it) }.map { f ->
                    Favorite(
                        TorrentItem(
                            trackerId = f.getString("trackerId"), tracker = f.getString("tracker"), title = f.getString("title"), size = f.optString("size"),
                            seeds = f.optInt("seeds"), peers = f.optInt("peers"), link = f.getString("link"), forum = f.optString("forum"), page = f.optString("page"),
                        ),
                        f.optString("poster").ifEmpty { null },
                        strings(f.optJSONArray("lists")).toSet(),
                        f.optString("section").let { s -> CatalogKind.entries.firstOrNull { it.name == s } },
                    )
                },
                strings(o.optJSONArray("lists")),
            )
        }.getOrDefault(FavoritesData())
    }
}

/** Favourites kept on the device. */
class Favorites(context: Context) {
    private val prefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)

    var data by mutableStateOf(FavoritesData.decode(prefs.getString(KEY, "").orEmpty()))
        private set

    fun change(edit: (FavoritesData) -> FavoritesData) {
        val next = edit(data)
        if (next == data) return
        data = next
        prefs.edit().putString(KEY, next.encode()).apply()
    }

    private companion object {
        const val KEY = "data"
    }
}
