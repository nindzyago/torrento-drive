package io.github.nindzyago.torrentodrive.playback

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What an entry tells: the player tried again after an error, gave up, waited long for data, or the app crashed. */
enum class LogKind { Retried, Failed, Stall, Crash }

/** One entry; [details] are lines for whoever looks into the problem, in English as they come from the player. */
data class LogEntry(val time: Long, val kind: LogKind, val film: String, val positionMs: Long, val summary: String, val details: List<String>)

/**
 * Playback problems, kept on the device and sent nowhere. Seen in Settings, or from a computer while the app is open:
 * `adb shell dumpsys activity io.github.nindzyago.torrentodrive/.MainActivity`. The system log is no use for this:
 * other apps on a box can push everything out of it within a minute.
 */
class PlaybackLog internal constructor(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "playback-log.json"))

    fun entries(): List<LogEntry> = synchronized(lock) {
        runCatching {
            val all = JSONArray(file.readText())
            // an entry of another version that can't be read is not worth losing the rest
            (0 until all.length()).mapNotNull { runCatching { read(all.getJSONObject(it)) }.getOrNull() }
        }.getOrDefault(emptyList())
    }

    fun add(entry: LogEntry) = synchronized(lock) {
        val kept = (listOf(entry) + entries()).take(LIMIT)
        runCatching {
            // a crash in the middle of writing must not lose the old entries
            val fresh = File(file.path + ".new")
            fresh.writeText(JSONArray(kept.map(::write)).toString())
            fresh.renameTo(file)
        }
        runCatching { Log.w("TorrentoPlayback", "${entry.kind}: ${entry.summary}") }
        Unit
    }

    fun clear() = synchronized(lock) { file.delete(); Unit }

    fun dump(out: PrintWriter) {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        entries().forEach { e ->
            out.println("${format.format(Date(e.time))} ${e.kind} at ${e.positionMs / 1000} s: ${e.summary} [${e.film}]")
            e.details.forEach { out.println("    $it") }
        }
    }

    /** Notes a crash of the app and lets it go on as usual. */
    fun catchCrashes() {
        if (catching) return // the activity may be created again in the same process
        catching = true
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { add(LogEntry(System.currentTimeMillis(), LogKind.Crash, "", 0, summary(e), causes(e))) }
            next?.uncaughtException(thread, e)
        }
    }

    private fun write(e: LogEntry) = JSONObject()
        .put("time", e.time).put("kind", e.kind.name).put("film", e.film).put("position", e.positionMs)
        .put("summary", e.summary).put("details", JSONArray(e.details))

    private fun read(o: JSONObject) = LogEntry(
        o.getLong("time"), LogKind.valueOf(o.getString("kind")), o.getString("film"), o.getLong("position"), o.getString("summary"),
        o.getJSONArray("details").let { d -> List(d.length()) { d.getString(it) } },
    )

    companion object {
        private const val LIMIT = 100
        private val lock = Any()
        private var catching = false

        private fun chain(e: Throwable) = generateSequence(e) { it.cause }.take(6)

        /** The deepest cause: that is what went wrong, the rest is who noticed. */
        fun summary(e: Throwable): String = chain(e).last().let { "${it.javaClass.simpleName}: ${it.message ?: "-"}" }.take(200)

        /** Every cause with the place it came from. */
        fun causes(e: Throwable): List<String> = chain(e).map {
            val at = it.stackTrace.take(3).joinToString(" < ") { s -> "${s.className.substringAfterLast('.')}.${s.methodName}:${s.lineNumber}" }
            "${it.javaClass.simpleName}: ${it.message.orEmpty().take(300)} ($at)"
        }.toList()
    }
}
