package io.github.nindzyago.torrentodrive.ui

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class PostersTest {
    private val card = IntSize(336, 148)

    @Test
    fun `a card poster keeps enough pixels to fill the card`() {
        assertEquals(1, Posters.sampleFor(600, 900, card))
        assertEquals(2, Posters.sampleFor(700, 1000, card))
        assertEquals(4, Posters.sampleFor(1400, 2100, card))
        // a wide picture is limited by its height
        assertEquals(2, Posters.sampleFor(4000, 400, card))
        assertEquals(1, Posters.sampleFor(100, 100, card))
    }

    @Test
    fun `a card shows the top of a tall poster and the middle of a wide one`() {
        assertEquals(IntRect(0, 0, 672, 296), Posters.cardCrop(672, 1000, card))
        assertEquals(IntRect(332, 0, 668, 148), Posters.cardCrop(1000, 148, card))
        assertEquals(IntRect(0, 0, 1, 1), Posters.cardCrop(1, 1, card))
    }
}
