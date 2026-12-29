package io.github.nindzyago.torrentodrive.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.net.SocketTimeoutException

/**
 * Waits for torrent data as long as it takes. The engine keeps a connection open and silent until the piece arrives,
 * and a rare piece can take minutes; ExoPlayer by itself gives up after four silences of 8 s and shows an error.
 */
@OptIn(UnstableApi::class)
internal class PatientLoading : DefaultLoadErrorHandlingPolicy() {
    /** Failures in a row that are not silence: the engine refused or dropped the connection. */
    private var failures = 0

    override fun getMinimumLoadableRetryCount(dataType: Int) = Int.MAX_VALUE

    override fun getRetryDelayMsFor(info: LoadErrorInfo): Long {
        if (generateSequence<Throwable>(info.exception) { it.cause }.any { it is SocketTimeoutException }) {
            failures = 0 // the engine answers, the piece is on its way
            return 0
        }
        failures = if (info.errorCount == 1) 1 else failures + 1
        val delay = super.getRetryDelayMsFor(info)
        return if (delay == C.TIME_UNSET || failures > MAX_FAILURES) C.TIME_UNSET else (failures - 1) * 1000L
    }

    companion object {
        private const val MAX_FAILURES = 4

        /** A seek waits for a silent read to end, so silence is cut short often and the read starts again. */
        private const val READ_TIMEOUT_MS = 3000

        fun sources(context: Context): MediaSource.Factory {
            val http = DefaultHttpDataSource.Factory().setReadTimeoutMs(READ_TIMEOUT_MS)
            return DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)).setLoadErrorHandlingPolicy(PatientLoading())
        }
    }
}

/**
 * What to do about a playback error before bothering the viewer: try the same place twice, then step over it, which is
 * what a viewer would do by hand. After [ATTEMPTS] failures close to each other it gives up.
 */
internal class Recovery {
    data class Step(val delayMs: Long, val skipMs: Long)

    private var attempts = 0
    private var failedAt = 0L

    /** The next attempt, or null when the viewer has to decide. */
    fun next(errorCode: Int, positionMs: Long): Step? {
        if (kotlin.math.abs(positionMs - failedAt) > SAME_PLACE_MS) attempts = 0
        failedAt = positionMs
        // no data to be had: skipping would only lose a part of the film
        val source = errorCode in PlaybackException.ERROR_CODE_IO_UNSPECIFIED until PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
        return when (++attempts) {
            1 -> Step(300, 0)
            2 -> Step(1500, 0)
            ATTEMPTS -> Step(1500, if (source) 0 else SKIP_MS)
            else -> null
        }
    }

    fun reset() { attempts = 0 }

    companion object {
        const val ATTEMPTS = 3
        const val SKIP_MS = 10_000L
        private const val SAME_PLACE_MS = 60_000L
    }
}
