package io.github.nindzyago.torrentodrive.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecoveryTest {
    private val sound = PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
    private val network = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED

    @Test
    fun triesTheSamePlaceTwiceThenStepsOverThenGivesUp() {
        val r = Recovery()
        assertEquals(listOf(0L, 0L, Recovery.SKIP_MS), List(3) { r.next(sound, 500_000)!!.skipMs })
        assertNull(r.next(sound, 510_000)) // where the step landed counts as the same place
    }

    @Test
    fun neverSkipsWhenThereIsNoData() {
        val r = Recovery()
        assertEquals(listOf(0L, 0L, 0L), List(3) { r.next(network, 500_000)!!.skipMs })
        assertNull(r.next(network, 500_000))
    }

    @Test
    fun anErrorFurtherOnStartsOver() {
        val r = Recovery()
        repeat(3) { r.next(sound, 0) }
        assertEquals(0L, r.next(sound, 600_000)!!.skipMs)
    }
}
