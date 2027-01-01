package io.github.nindzyago.torrentodrive

import io.github.nindzyago.torrentodrive.Genre.*
import io.github.nindzyago.torrentodrive.trackers.Browse
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenreTest {
    private fun item(title: String) = TorrentItem("t", "T", title, "1 GB", 1, 0, title)

    @Test fun readsWhatUploadersWrite() {
        assertEquals(setOf(Action, Thriller, Drama), Genre.of("Боевик, триллер, драма"))
        assertEquals(setOf(Romance), Genre.of("мелодрама"))
        assertEquals(setOf(Fantasy, Adventure, Family), Genre.of("фэнтези, приключения, семейный"))
        assertEquals(emptySet<Genre>(), Genre.of(""))
    }

    @Test fun titlesTellGenresOnlyInBrackets() {
        assertEquals(setOf(Drama, History), Genre.inTitle("Падение империи / Fall of the Empire (Иван Иванов) [2024, США, драма, история, WEB-DL 1080p]"))
        assertEquals(emptySet<Genre>(), Genre.inTitle("Американская история ужасов / American Horror Story [S01] (2011) BDRip"))
    }

    @Test fun onlyGenresWithEnoughFilmsAreOffered() {
        val items = (1..3).map { item("Ужас $it [2026, ужасы, драма]") } + item("Смех [2026, комедия, драма]") + item("Ужас 1 [2026, ужасы, комедия, BDRip]")
        assertEquals(listOf(Drama, Horror), GenreRules.offered(items) { Genre.inTitle(it.title) })
    }

    @Test fun survivesSavingAndGarbage() {
        val found = mapOf("дюна|2021" to setOf(SciFi, Drama), "без жанра|2020" to emptySet())
        assertEquals(found, GenreRules.decode(GenreRules.encode(found)))
        assertEquals(mapOf("x" to emptySet<Genre>()), GenreRules.decode("garbage\nx\tNoSuch\n"))
        assertEquals(GenreRules.MAX, GenreRules.decode(GenreRules.encode((1..GenreRules.MAX + 9).associate { "f$it" to setOf(War) })).size)
    }

    @Test fun listsOfTheOldVersionAreShownButStale() {
        val now = System.currentTimeMillis()
        val old = ShelfCache.decode(ShelfCache.encode(ShelfBatch(now, mapOf("1" to listOf(item("А"))))).replace("shelves 2", "shelves 1"))!!
        assertEquals(1, old.sections.getValue("1").size)
        assertTrue(!ShelfRules.isFresh(old, now))
        assertEquals(1, CatalogRules.merge(Browse.New, old.sections.values.toList()).size)
    }
}
