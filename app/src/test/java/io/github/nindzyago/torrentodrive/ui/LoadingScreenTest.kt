package io.github.nindzyago.torrentodrive.ui

import io.github.nindzyago.torrentodrive.engine.TorrentStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoadingScreenTest {
    private fun stats(seeders: Int = 0, peers: Int = 0, speed: Long = 0, done: Long = 0, size: Long = 0) =
        TorrentStats(seeders, peers, peers, speed, done, size)

    @Test
    fun `nobody there is no alarm until the search had its time`() {
        assertEquals(LoadPhase.Connecting, loadPhase(null, waited = true))
        assertEquals(LoadPhase.Connecting, loadPhase(stats(), waited = false))
        assertEquals(LoadPhase.Nobody, loadPhase(stats(), waited = true))
    }

    @Test
    fun `connected without data yet is still connecting`() {
        assertEquals(LoadPhase.Connecting, loadPhase(stats(seeders = 1, peers = 1, size = 100), waited = true))
    }

    @Test
    fun `what has come in keeps its progress when everybody leaves`() {
        assertEquals(LoadPhase.Loading, loadPhase(stats(done = 10, size = 100), waited = true))
    }

    @Test
    fun `time left is rounded up and unknown without speed`() {
        assertEquals(4, secondsLeft(stats(speed = 30, done = 10, size = 101)))
        assertNull(secondsLeft(stats(done = 10, size = 100)))
        assertNull(secondsLeft(stats(speed = 30, done = 100, size = 100)))
    }
}
