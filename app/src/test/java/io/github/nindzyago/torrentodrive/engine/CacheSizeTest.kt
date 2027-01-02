package io.github.nindzyago.torrentodrive.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheSizeTest {
    private val mb = 1024L * 1024
    private fun size(totalMb: Long) = TorrentEngine.cacheSize(totalMb * mb) / mb

    @Test
    fun `grows with the memory of the box within limits`() {
        assertTrue("a 2 GB box reports a little less", size(1938) in 155..165)
        assertEquals(64, size(512))
        assertEquals(384, size(8192))
    }
}
