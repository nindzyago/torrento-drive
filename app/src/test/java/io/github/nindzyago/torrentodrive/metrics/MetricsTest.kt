package io.github.nindzyago.torrentodrive.metrics

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate

class MetricsTest {
    private val formats = PlaybackWatch.Formats("mkv", "hevc", "ac3")

    @Test
    fun `a device is counted once per day, week and month`() {
        val counted = mutableMapOf<String, String>()
        fun open(date: String) = Periods.due(LocalDate.parse(date), counted::get).also { counted += it }.keys.toList()
        assertEquals(listOf("install", "active_day", "active_week", "active_month"), open("2026-12-29"))
        assertEquals(emptyList<String>(), open("2026-12-29"))
        assertEquals(listOf("active_day"), open("2026-12-30"))
        // a new month inside the same ISO week
        assertEquals(listOf("active_day", "active_month"), open("2027-01-01"))
        assertEquals(listOf("active_day", "active_week"), open("2027-01-04"))
    }

    @Test
    fun `counters add up and survive a failed send`() {
        val c = Counters()
        repeat(3) { c.add(Event("launch")) }
        val taken = c.take()
        c.add(Event("launch"))
        c.putBack(taken)
        assertEquals(mapOf(Event("launch") to 4), c.take())
        assertTrue(c.take().isEmpty())
    }

    @Test
    fun `an error is put down to what the viewer has just done`() {
        var now = 0L
        val events = mutableListOf<Event>()
        val watch = PlaybackWatch({ now }, events::add)
        fun after() = events.last().props["after"]
        watch.error("X", null, formats, shown = true)
        assertEquals("start", after())
        watch.ready(formats)
        watch.playing(true)
        now += 60_000
        watch.error("X", null, formats, shown = true)
        assertEquals("playing", after())
        watch.did("audio_track")
        now += 2_000
        watch.error("X", null, formats, shown = true)
        assertEquals("audio_track", after())
        now += 6 * 60_000
        watch.end()
        assertEquals(Event("watched", mapOf("minutes" to "5-30")), events.last())
        watch.error("X", null, formats, shown = true)
        assertEquals("start", after())
    }

    @Test
    fun `messages with titles and addresses never get in`() {
        val e = RuntimeException("wrapper", IOException("http://127.0.0.1/Secret Film.mkv"))
        val crash = crashEvent(e)
        assertEquals("IOException", crash.props["error"])
        assertTrue(crash.props.getValue("place").startsWith("MetricsTest.kt:"))
        val events = mutableListOf<Event>()
        PlaybackWatch({ 0 }, events::add).error("ERROR_CODE_IO_UNSPECIFIED", e, formats, shown = true)
        assertTrue((events + crash).none { "Secret" in it.toString() || "127.0.0.1" in it.toString() })
    }

    /** The same file is posted to the server in analytics/test: the two sides can't drift apart. */
    @Test
    fun `the request is what the server's tests expect`() {
        val events = linkedMapOf(
            Event("install") to 1,
            Event("active_day") to 1,
            Event("launch") to 1,
            Event("search", mapOf("source" to "voice", "result" to "found")) to 2,
            Event("tracker", mapOf("id" to "rutracker", "result" to "timeout")) to 1,
            Event("open", mapOf("from" to "search", "result" to "ok")) to 1,
        )
        PlaybackWatch({ 0 }) { events[it] = 1 }.run {
            ready(formats)
            did("seek")
            error("ERROR_CODE_DECODING_FAILED", IllegalStateException(), formats, shown = false)
            end()
        }
        events[Event("stall")] = 1
        events[Event("feature", mapOf("name" to "audio_track"))] = 3
        events[Event("connection", mapOf("method" to "byedpi", "trackers" to "all"))] = 1
        events[Event("crash", mapOf("error" to "IOException", "place" to "App.kt:120"))] = 1
        val expected = JSONObject(File("../analytics/test/app-request.json").readText())
        assertEquals(plain(expected), plain(JSONObject(Counters.body("0.8.0", events))))
    }

    private fun plain(json: Any): Any = when (json) {
        is JSONObject -> json.keys().asSequence().associateWith { plain(json.get(it)) }
        is JSONArray -> List(json.length()) { plain(json.get(it)) }
        else -> json
    }
}
