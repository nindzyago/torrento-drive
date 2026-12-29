package io.github.nindzyago.torrentodrive.metrics

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import io.github.nindzyago.torrentodrive.BuildConfig
import io.github.nindzyago.torrentodrive.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Anonymous usage counters (see PRIVACY.md): how many devices use the app, which features, what fails.
 * No identifiers, no queries, no titles. Nothing is sent until the notice was answered, or when it was answered with "off".
 * Builds without METRICS_URL (every build but the project's releases) have none of this.
 *
 * To count something new, call [count] and allow the event in analytics/src/events.js: the server drops what it doesn't know.
 */
object Metrics {
    val available = BuildConfig.METRICS_URL.isNotEmpty()

    /** The answer to the notice: null until given. */
    val allowed = mutableStateOf<Boolean?>(null)

    private lateinit var prefs: SharedPreferences
    private val counters = Counters()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sending = Mutex()

    /** Once per process, before anything is counted. */
    fun start(context: Context) {
        if (!available || ::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("metrics", Context.MODE_PRIVATE)
        if (prefs.contains(ALLOWED)) allowed.value = prefs.getBoolean(ALLOWED, false)
        count("launch")
        prefs.getString(CRASH, null)?.split('|')?.takeIf { it.size == 2 }?.let { (error, place) ->
            count("crash", "error" to error, "place" to place)
        }
        prefs.edit().remove(CRASH).apply()
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val crash = crashEvent(e).props
                // commit, not apply: the process is about to end
                if (allowed.value == true) prefs.edit().putString(CRASH, "${crash["error"]}|${crash["place"]}").commit()
            }
            next?.uncaughtException(thread, e)
        }
    }

    fun choose(on: Boolean) {
        allowed.value = on
        // switched off: also forget what was counted and when
        if (on) prefs.edit().putBoolean(ALLOWED, true).apply() else {
            counters.take()
            prefs.edit().remove(CRASH).putBoolean(ALLOWED, false).apply()
        }
        send()
    }

    fun count(name: String, vararg props: Pair<String, String>) = count(Event(name, mapOf(*props)))

    internal fun count(event: Event) {
        // before the notice is answered counters wait in memory; "off" drops them
        if (available && allowed.value != false) counters.add(event)
    }

    /** Sends what has been counted. Without a connection it stays in memory until the next call. */
    fun send() {
        if (!available || allowed.value != true) return
        scope.launch {
            sending.withLock {
                val periods = Periods.due(LocalDate.now(ZoneOffset.UTC)) { prefs.getString(it, null) }
                val counted = counters.take()
                val events = periods.keys.associate { Event(it) to 1 } + counted
                if (events.isEmpty()) return@withLock
                val request = Request.Builder().url(BuildConfig.METRICS_URL)
                    .post(Counters.body(BuildConfig.VERSION_NAME, events).toRequestBody("application/json".toMediaType()))
                    .build()
                val sent = runCatching { Http.client.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
                when {
                    sent -> prefs.edit().apply { periods.forEach { (name, key) -> putString(name, key) } }.apply()
                    allowed.value == true -> counters.putBack(counted)
                }
            }
        }
    }

    private const val ALLOWED = "allowed"
    private const val CRASH = "crash"
}
