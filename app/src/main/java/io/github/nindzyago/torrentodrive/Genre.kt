package io.github.nindzyago.torrentodrive

import androidx.annotation.StringRes
import io.github.nindzyago.torrentodrive.trackers.TorrentItem

/** Genres to pick from on the catalogue's screens, in the order they are offered. [words]: how uploaders write them. */
enum class Genre(@param:StringRes val title: Int, words: String) {
    Action(R.string.genre_action, "боевик|action"),
    Comedy(R.string.genre_comedy, "комеди|comedy"),
    Drama(R.string.genre_drama, "(?<!\\p{L})драм|(?<!\\p{L})drama"),
    Thriller(R.string.genre_thriller, "триллер|thriller"),
    SciFi(R.string.genre_scifi, "фантастик|sci-?fi|science fiction"),
    Fantasy(R.string.genre_fantasy, "фэнтези|фентези|сказк|fantasy"),
    Crime(R.string.genre_crime, "криминал|crime"),
    Detective(R.string.genre_detective, "детектив|mystery"),
    Horror(R.string.genre_horror, "ужас|horror"),
    Romance(R.string.genre_romance, "мелодрам|романтик|romance"),
    Adventure(R.string.genre_adventure, "приключени|adventure"),
    Family(R.string.genre_family, "семейн|детский|family"),
    History(R.string.genre_history, "истори|биографи|history|biography"),
    War(R.string.genre_war, "военн|war(?!\\p{L})");

    private val regex = Regex(words, RegexOption.IGNORE_CASE)

    companion object {
        private val brackets = Regex("\\[([^\\[\\]]*,[^\\[\\]]*)]")

        /** "Боевик, триллер, драма" as written on a release's page. */
        fun of(text: String): Set<Genre> = entries.filterTo(mutableSetOf()) { it.regex.containsMatchIn(text) }

        /** RuTracker puts genres into the title: "… [2024, США, драма, история, WEB-DL 1080p]". The film's own name doesn't count. */
        fun inTitle(title: String): Set<Genre> = of(brackets.findAll(title).joinToString(",") { it.groupValues[1] })
    }
}

object GenreRules {
    /** A genre is offered once this many films of it are there. */
    const val MIN = 3

    /** Found genres keep at most this many films (the newest), so the file doesn't grow forever. */
    const val MAX = 2_000

    /** The genres worth offering for these releases. */
    fun offered(items: List<TorrentItem>, genresOf: (TorrentItem) -> Set<Genre>): List<Genre> {
        val films = items.distinctBy { ShelfRules.titleKey(it.title) }.map(genresOf)
        return Genre.entries.filter { g -> films.count { g in it } >= MIN }
    }

    /** One film a line: its key, a tab, genres. A film whose page names none is kept too, so it isn't looked up again. */
    fun encode(found: Map<String, Set<Genre>>): String =
        found.entries.toList().takeLast(MAX).joinToString("") { (k, v) -> k.replace(Regex("[\\t\\r\\n]"), " ") + "\t" + v.joinToString(",") { it.name } + "\n" }

    fun decode(text: String): Map<String, Set<Genre>> = text.lines().mapNotNull { line ->
        line.split("\t").takeIf { it.size == 2 }?.let { (k, v) -> k to Genre.entries.filterTo(mutableSetOf()) { g -> g.name in v.split(",") } }
    }.toMap(LinkedHashMap())
}
