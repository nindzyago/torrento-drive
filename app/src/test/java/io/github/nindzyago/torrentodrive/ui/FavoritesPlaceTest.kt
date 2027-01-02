package io.github.nindzyago.torrentodrive.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FavoritesPlaceTest {
    private val keys = List(40) { "film $it" }

    @Test
    fun `cards come back as they were scrolled`() =
        assertEquals(ScrollSpot(12, 30), FavoritesPlace(key = "film 20", scroll = ScrollSpot(12, 30)).start(keys))

    @Test
    fun `a card that has moved away is looked for`() {
        assertEquals(ScrollSpot(39), FavoritesPlace(key = "film 39", scroll = ScrollSpot(12, 30)).start(keys))
        assertEquals(ScrollSpot(2), FavoritesPlace(key = "film 2", scroll = ScrollSpot(12, 30)).start(keys))
    }

    @Test
    fun `without the card the list starts from its beginning`() {
        assertEquals(ScrollSpot(), FavoritesPlace(key = "gone", scroll = ScrollSpot(12, 30)).start(keys))
        assertEquals(ScrollSpot(), FavoritesPlace().start(keys))
    }
}
