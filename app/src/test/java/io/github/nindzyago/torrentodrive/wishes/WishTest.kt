package io.github.nindzyago.torrentodrive.wishes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WishTest {
    @Test
    fun `added speech becomes another sentence`() {
        assertEquals("Хочу таймер сна", Wish.join("", "хочу таймер сна"))
        assertEquals("Хочу таймер сна. На час", Wish.join("Хочу таймер сна", " на час "))
        assertEquals("Is it possible? Please", Wish.join("Is it possible?", "please"))
        assertEquals("Хочу таймер", Wish.join("Хочу таймер", " "))
        assertEquals(Wish.MAX_TEXT, Wish.join("я".repeat(400), "ю".repeat(400)).length)
    }

    @Test
    fun `waiting wishes survive being stored`() {
        val wishes = listOf(Wish.of("Кавычки \" и\nстрока", "ru", "0.9.0"), Wish.of("Sleep timer", "en", "0.9.0"))
        assertEquals(wishes, Wish.list(Wish.text(wishes)))
        assertNotEquals(wishes[0].id, wishes[1].id)
        assertEquals(emptyList<Wish>(), Wish.list(null))
        assertEquals(emptyList<Wish>(), Wish.list("{broken"))
    }

    @Test
    fun `only a wish the server can never take is given up`() {
        assertEquals(Sent.Issue(21), outcome(201, """{"author":true,"issue":21}"""))
        assertEquals(Sent.ToAuthor, outcome(201, """{"author":false,"issue":null}"""))
        assertEquals(Sent.Refused, outcome(400, ""))
        for (status in listOf(0, 404, 429, 500, 503)) assertEquals(Sent.Later, outcome(status, ""))
    }

    @Test
    fun `a TV is unlinked only when the server says so`() {
        assertFalse(isAuthor("""{"author":false,"issue":null}"""))
        assertTrue(isAuthor("""{"author":true}"""))
        assertTrue(isAuthor("<html>"))
    }
}
