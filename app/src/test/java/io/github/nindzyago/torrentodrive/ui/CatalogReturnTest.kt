package io.github.nindzyago.torrentodrive.ui

import io.github.nindzyago.torrentodrive.CatalogKind
import io.github.nindzyago.torrentodrive.trackers.Browse
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogReturnTest {
    private val keys = ('a'..'j').map { it.toString() }

    /** "e" opened with "c" the first visible card, partly past the edge. */
    private val back = CatalogReturn(
        CatalogKind.entries.first(), Browse.Popular, "e", itemIndex = 4, page = ScrollSpot(),
        rows = mapOf(Browse.Popular to ScrollSpot(2, 30), Browse.New to ScrollSpot(3, 10)),
    )

    @Test
    fun `an unchanged row comes back as it was`() = assertEquals(ScrollSpot(2, 30), back.rowSpot(Browse.Popular, keys))

    @Test
    fun `the row follows the opened card when it has moved`() {
        assertEquals(ScrollSpot(3, 30), back.rowSpot(Browse.Popular, listOf("new") + keys))
        assertEquals(ScrollSpot(1, 30), back.rowSpot(Browse.Popular, keys - "a"))
    }

    @Test
    fun `a card moved to the beginning is shown from the beginning`() =
        assertEquals(ScrollSpot(), back.rowSpot(Browse.Popular, listOf("e") + (keys - "e")))

    @Test
    fun `without the card the row stays where it was`() = assertEquals(ScrollSpot(2, 30), back.rowSpot(Browse.Popular, keys - "e"))

    @Test
    fun `the other row keeps its own place`() = assertEquals(ScrollSpot(3, 10), back.rowSpot(Browse.New, keys))
}
