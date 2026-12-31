package io.github.nindzyago.torrentodrive

import io.github.nindzyago.torrentodrive.trackers.Browse
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import io.github.nindzyago.torrentodrive.trackers.TrackerSection
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogTest {
    private fun kind(title: String, video: Boolean = true) = CatalogKind.of(TrackerSection("1", title, video))
    private fun item(title: String, seeds: Int) = TorrentItem("t", "T", title, "1 GB", seeds, 0, "magnet:$title$seeds")

    @Test fun trackersOwnSectionsGoToTheirScreens() {
        listOf("Наше кино", "Зарубежное кино", "Арт-хаус и авторское кино", "Зарубежные фильмы", "Наши фильмы").forEach { assertEquals(it, CatalogKind.Films, kind(it)) }
        listOf("Русские сериалы", "Зарубежные сериалы", "Наши сериалы").forEach { assertEquals(it, CatalogKind.Series, kind(it)) }
        listOf("Мультфильмы", "Мультсериалы", "Мультипликация").forEach { assertEquals(it, CatalogKind.Cartoons, kind(it)) }
        listOf("Документальные фильмы и телепередачи", "Научно-популярные фильмы").forEach { assertEquals(it, CatalogKind.Documentaries, kind(it)) }
        assertEquals(CatalogKind.Anime, kind("Аниме"))
        listOf("Телевизор", "Спорт и Здоровье").forEach { assertEquals(it, CatalogKind.Other, kind(it)) }
    }

    @Test fun hdCopiesSwitchedOnJoinTheirKind() {
        assertEquals(CatalogKind.Series, kind("Зарубежные сериалы (HD Video)", video = false))
        assertEquals(CatalogKind.Documentaries, kind("Документальные (HD Video)", video = false))
        assertEquals(CatalogKind.Films, kind("UHD Video", video = false))
    }

    @Test fun whatIsNotVideoIsNeverAmongFilms() {
        listOf("Книги о кино", "Кино, театр, ТВ, мультипликация, цирк", "Спортивные турниры, фильмы и передачи", "Игры для Windows", "Софт")
            .forEach { assertEquals(it, CatalogKind.Other, kind(it, video = false)) }
    }

    @Test fun onlyFilmsAndSeriesAreOnAtFirst() =
        assertEquals(listOf(CatalogKind.Films, CatalogKind.Series), CatalogKind.entries.filter { it.onByDefault })

    @Test fun popularPutsTheMostSeededFirstAndEachFilmOnce() {
        val row = CatalogRules.merge(Browse.Popular, listOf(listOf(item("А (2026) 1080p", 50), item("Б (2026)", 5)), listOf(item("А (2026) 2160p", 90), item("В (2026)", 20))))
        assertEquals(listOf(90, 20, 5), row.map { it.seeds })
    }

    @Test fun newTakesTheSectionsInTurn() {
        val row = CatalogRules.merge(Browse.New, listOf(listOf(item("А", 1), item("Б", 2), item("В", 3)), listOf(item("Г", 4)), emptyList()))
        assertEquals(listOf("А", "Г", "Б", "В"), row.map { it.title })
    }

    @Test fun rowIsLimited() = assertEquals(CatalogRules.ROW, CatalogRules.merge(Browse.New, listOf((1..50).map { item("Фильм $it", it) })).size)
}
