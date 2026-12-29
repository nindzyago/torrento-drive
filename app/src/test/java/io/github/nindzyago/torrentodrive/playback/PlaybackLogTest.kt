package io.github.nindzyago.torrentodrive.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class PlaybackLogTest {
    private val file = File.createTempFile("log", ".json").apply { delete(); deleteOnExit() }

    private fun entry(n: Int) = LogEntry(n.toLong(), LogKind.Failed, "Film \"$n\"", 1000, "Timeout: -", listOf("a", "b"))

    @Test
    fun keepsTheNewestFirstAndNoMoreThanAHundred() {
        repeat(105) { PlaybackLog(file).add(entry(it)) }
        val all = PlaybackLog(file).entries()
        assertEquals(100, all.size)
        assertEquals(entry(104), all.first())
        PlaybackLog(file).clear()
        assertTrue(PlaybackLog(file).entries().isEmpty())
    }

    @Test
    fun namesTheDeepestCause() {
        val e = RuntimeException("Source error", IOException("timeout"))
        assertEquals("IOException: timeout", PlaybackLog.summary(e))
        assertEquals(2, PlaybackLog.causes(e).size)
    }
}
