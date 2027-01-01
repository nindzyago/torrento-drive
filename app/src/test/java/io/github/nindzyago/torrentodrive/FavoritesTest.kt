package io.github.nindzyago.torrentodrive

import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FavoritesTest {
    private fun item(title: String, link: String = title) = TorrentItem("t", "T", title, "1 GB", 5, 1, link, "f", "p")
    private val old = item("Морозко (Александр Роу) [1964, сказка, BDRip]")
    private val new = item("Морозко (Эдуард Бордуков) [2026, фэнтези, WEB-DL 1080p]")

    @Test fun anotherReleaseIsTheSameFilm() {
        val data = FavoritesData().add(new, null)
        assertNotNull(data[item("Морозко (2026) WEB-DL 2160p", "other")])
        assertNull(data[old])
        assertEquals(1, data.add(item("Морозко (2026) WEB-DL 2160p"), null).films.size)
    }

    @Test fun newestComesFirst() = assertEquals(listOf(old, new), FavoritesData().add(new, null).add(old, null).films.map { it.item })

    @Test fun listsAreOptionalAndKeepTheirFilms() {
        var data = FavoritesData().add(old, null).add(new, "http://p").addList("  для   детей ")
        assertEquals(listOf("Для детей"), data.lists)
        data = data.toggle(old, "Для детей")
        assertEquals(listOf(old), data.inList("Для детей").map { it.item })
        assertEquals(2, data.inList(null).size)
        data = data.renameList("Для детей", "малышам")
        assertEquals(listOf(old), data.inList("Малышам").map { it.item })
        data = data.deleteList("Малышам")
        assertEquals(emptyList<String>(), data.lists)
        assertEquals(listOf(emptySet<String>(), emptySet()), data.films.map { it.lists })
    }

    @Test fun aNameIsTakenOnce() {
        val data = FavoritesData().addList("Детям").addList("детям").addList(" ").addList("Позже")
        assertEquals(listOf("Детям", "Позже"), data.lists)
        assertEquals(data, data.renameList("Позже", "детям"))
        assertEquals(listOf("Детям", "ПОЗЖЕ"), data.renameList("Позже", "ПОЗЖЕ").lists)
    }

    @Test fun filmsAndSeriesApart() {
        val series = item("Шерлок / Sherlock [01x01-03 из 03] (2010) BDRip 1080p")
        val film = item("Дюна / Dune (2021) BDRip 1920x1080")
        val onlyFilms = FavoritesData().add(film, null)
        assertEquals(emptyList<CatalogKind>(), onlyFilms.kinds)
        val data = onlyFilms.add(series, null)
        assertEquals(listOf(CatalogKind.Films, CatalogKind.Series), data.kinds)
        assertEquals(listOf(series), data.ofKind(CatalogKind.Series).map { it.item })
        // the forum's name and, above all, the catalogue know better than the title
        assertEquals(CatalogKind.Series, CatalogKind.of(film.copy(forum = "Зарубежные сериалы")))
        assertEquals(CatalogKind.Anime, FavoritesData().add(film, null, CatalogKind.Anime).films.single().kind)
    }

    @Test fun survivesSavingAndGarbage() {
        val data = FavoritesData().add(old, null).add(new, "http://p", CatalogKind.Series).addList("Детям").toggle(new, "Детям")
        assertEquals(data, FavoritesData.decode(data.encode()))
        assertEquals(FavoritesData(), FavoritesData.decode(""))
        assertEquals(FavoritesData(), FavoritesData.decode("{\"films\":1}"))
    }
}
