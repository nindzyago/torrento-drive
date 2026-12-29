package io.github.nindzyago.torrentodrive.metrics

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.IsoFields

/** What happened, how many times. [props] take a few fixed words, never text from the user or from a release. */
internal data class Event(val name: String, val props: Map<String, String> = emptyMap())

/** Counters waiting to be sent. The order in which things happened is not kept. */
internal class Counters {
    private val counts = LinkedHashMap<Event, Int>()

    @Synchronized
    fun add(event: Event, n: Int = 1) {
        if (event in counts || counts.size < LIMIT) counts[event] = (counts[event] ?: 0) + n
    }

    /** Hands over everything counted so far and starts from zero. */
    @Synchronized
    fun take(): Map<Event, Int> = LinkedHashMap(counts).also { counts.clear() }

    /** Puts back what could not be sent. */
    fun putBack(events: Map<Event, Int>) = events.forEach { (event, n) -> add(event, n) }

    companion object {
        /** The server takes 100 in one request; the rest is for [Periods]. */
        const val LIMIT = 90

        fun body(version: String, events: Map<Event, Int>): String = JSONObject()
            .put("version", version)
            .put("events", JSONArray(events.map { (e, n) -> JSONObject().put("name", e.name).put("props", JSONObject(e.props)).put("n", n) }))
            .toString()
    }
}

/**
 * Tells how many devices use the app without giving a device any identifier: the device itself remembers the last
 * day, week and month it was counted in, and reports each only once. The server just adds the reports up.
 */
internal object Periods {
    fun keys(date: LocalDate): Map<String, String> = linkedMapOf(
        "install" to "once",
        "active_day" to date.toString(),
        "active_week" to "${date.get(IsoFields.WEEK_BASED_YEAR)}-W${date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}",
        "active_month" to "${date.year}-${date.monthValue}",
    )

    /** The periods this device has not been counted in yet. */
    fun due(date: LocalDate, counted: (String) -> String?): Map<String, String> = keys(date).filter { (name, key) -> counted(name) != key }
}

/** Where the app crashed: the kind of error and the line of our code, without the message (it may quote a title or an address). */
internal fun crashEvent(e: Throwable): Event {
    val root = generateSequence(e) { it.cause }.take(10).last()
    val frame = root.stackTrace.firstOrNull { it.className.startsWith("io.github.nindzyago.") } ?: root.stackTrace.firstOrNull()
    return Event("crash", mapOf("error" to word(root.javaClass.simpleName), "place" to word(frame?.let { "${it.fileName}:${it.lineNumber}" })))
}

/** Fits a technical name into what the server accepts. */
internal fun word(text: String?): String =
    text.orEmpty().replace(Regex("[^A-Za-z0-9_.:/+-]"), "").take(60).ifEmpty { "unknown" }
