package io.github.nindzyago.torrentodrive.metrics

/**
 * Follows one video in the player and counts: that it started, for how long it played, and errors together with what the
 * viewer had just done (started, seeked, switched the audio track…). Formats are codec names; the file's name is not used.
 */
internal class PlaybackWatch(
    private val clock: () -> Long,
    private val count: (Event) -> Unit,
) {
    data class Formats(val container: String, val video: String, val audio: String) {
        fun props() = mapOf("container" to word(container), "video" to word(video), "audio" to word(audio))
    }

    private var action = "start"
    private var actionAt = clock()
    private var started = false
    private var playingSince: Long? = null
    private var played = 0L

    /** The viewer did something that may upset the player: seek, audio_track, subtitles, retry. */
    fun did(what: String) {
        action = what
        actionAt = clock()
    }

    fun ready(formats: Formats) {
        if (started) return
        started = true
        count(Event("play", formats.props()))
    }

    fun playing(on: Boolean) {
        val now = clock()
        playingSince?.let { played += now - it }
        playingSince = if (on) now else null
    }

    /** [shown]: the viewer got the error on the screen; otherwise the player tries again by itself. */
    fun error(code: String, cause: Throwable?, formats: Formats, shown: Boolean) {
        val after = if (started && clock() - actionAt > ACTION_MS) "playing" else action
        val root = cause?.let { c -> generateSequence(c) { it.cause }.take(10).last() }
        count(Event("play_error", formats.props() + mapOf("code" to word(code), "cause" to word(root?.javaClass?.simpleName), "after" to after, "outcome" to if (shown) "shown" else "retried")))
    }

    /** The video was closed or another one replaces it. */
    fun end() {
        playing(false)
        if (started) {
            val minutes = played / 60_000
            val bucket = when {
                minutes < 5 -> "0-5"
                minutes < 30 -> "5-30"
                minutes < 90 -> "30-90"
                else -> "90+"
            }
            count(Event("watched", mapOf("minutes" to bucket)))
        }
        action = "start"
        actionAt = clock()
        started = false
        played = 0
    }

    private companion object {
        /** An error this soon after an action is put down to it. */
        const val ACTION_MS = 15_000L
    }
}
