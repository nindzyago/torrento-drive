package io.github.nindzyago.torrentodrive

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateOf
import io.github.nindzyago.torrentodrive.trackers.Browse
import io.github.nindzyago.torrentodrive.trackers.Category
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import io.github.nindzyago.torrentodrive.trackers.TrackerSection

/** A screen of the catalogue, beside Search: what the sections of all trackers are sorted into. */
enum class CatalogKind(@param:StringRes val title: Int, val onByDefault: Boolean) {
    Films(R.string.kind_films, true),
    Series(R.string.kind_series, true),
    Cartoons(R.string.kind_cartoons, false),
    Anime(R.string.kind_anime, false),
    Documentaries(R.string.kind_documentaries, false),
    Other(R.string.kind_other, false);

    companion object {
        // the order matters: "Мультсериалы" are cartoons, "Документальные фильмы" are not films
        private val words = listOf(
            Anime to Regex("аниме|anime"),
            Cartoons to Regex("мульт|cartoon|animat"),
            Documentaries to Regex("документал|научно-поп|documentar"),
            Series to Regex("сериал|series|tv show"),
            Films to Regex("кино|фильм|movie|film|hd video|dvd video"),
        )

        /** About films or named like them, but not films: only for sections that are off until someone switches them on. */
        private val notVideo = Regex("книг|журнал|игр|музык|саундтрек|театр|спорт|обуч|курс|трейлер|book|game|music|sport")

        /**
         * By the section's name; sport, television, games and whatever else has no screen of its own is [Other].
         * HD and DVD copies aren't [TrackerSection.video], but once switched on they belong with the rest of their kind.
         */
        fun of(section: TrackerSection): CatalogKind {
            val title = section.title.lowercase()
            return if (!section.video && notVideo.containsMatchIn(title)) Other else words.firstOrNull { it.second.containsMatchIn(title) }?.first ?: Other
        }

        /** A single release, by its forum if the tracker names it, otherwise by what its title gives away. */
        fun of(item: TorrentItem): CatalogKind {
            val forum = item.forum.lowercase()
            if (!notVideo.containsMatchIn(forum)) words.firstOrNull { it.second.containsMatchIn(forum) }?.let { return it.first }
            return when (item.category) {
                Category.Movies -> Films
                Category.Series -> Series
                Category.Cartoons -> Cartoons
                Category.Docs -> Documentaries
                Category.Sport, Category.Music, Category.Other -> Other
            }
        }
    }
}

object CatalogRules {
    /** How many releases a row of the catalogue shows. */
    const val ROW = 30

    /**
     * One row out of several sections of several trackers, each title once. Popular: most seeders first.
     * New: the trackers don't say when a release appeared, only in which order, so the sections take turns.
     */
    fun merge(browse: Browse, sections: List<List<TorrentItem>>): List<TorrentItem> {
        val all = when (browse) {
            Browse.Popular -> sections.flatten().sortedByDescending { it.seeds }
            Browse.New -> (0 until (sections.maxOfOrNull { it.size } ?: 0)).flatMap { i -> sections.mapNotNull { it.getOrNull(i) } }
        }
        return all.distinctBy { ShelfRules.titleKey(it.title) }.take(ROW)
    }
}

/** Which screens of the catalogue stand beside Search, chosen in settings. With none, there is only Search and no menu. */
class CatalogSwitches(context: Context) {
    private val prefs = context.getSharedPreferences("catalog", Context.MODE_PRIVATE)
    private val flipped = mutableStateOf(prefs.getStringSet(KEY, emptySet()).orEmpty())

    val on: List<CatalogKind> get() = CatalogKind.entries.filter(::isOn)

    fun isOn(kind: CatalogKind) = kind.onByDefault != (kind.name in flipped.value)

    fun toggle(kind: CatalogKind) {
        flipped.value = if (kind.name in flipped.value) flipped.value - kind.name else flipped.value + kind.name
        prefs.edit().putStringSet(KEY, flipped.value).apply()
    }

    private companion object {
        const val KEY = "flipped"
    }
}
