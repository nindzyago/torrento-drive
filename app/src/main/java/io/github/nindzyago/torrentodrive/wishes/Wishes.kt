package io.github.nindzyago.torrentodrive.wishes

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import io.github.nindzyago.torrentodrive.BuildConfig
import io.github.nindzyago.torrentodrive.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** What became of a wish. */
sealed interface Sent {
    /** It is with the author, who decides what to do with it. */
    data object ToAuthor : Sent
    /** Said on the author's own TV: already an issue on GitHub. */
    data class Issue(val number: Int) : Sent
    /** Couldn't be sent now: kept on this device and sent on a later start. */
    data object Later : Sent
    /** The server will never take it. */
    data object Refused : Sent
}

/**
 * Wishes for the app, said into the remote (analytics/src/wishes.js is the other end). Sent only when the user presses Send,
 * whatever the statistics switch says: the text, its language and the app's version.
 * They go to the counters' server, so builds without METRICS_URL have no wishes either.
 */
object Wishes {
    private val server = BuildConfig.METRICS_URL.takeIf { it.endsWith("/count") }?.removeSuffix("/count")
    val available = server != null

    /** This is the author's TV: its wishes become issues at once. */
    val linked = mutableStateOf(false)

    private lateinit var prefs: SharedPreferences
    private val sending = Mutex()

    fun start(context: Context) {
        if (!available || ::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("wishes", Context.MODE_PRIVATE)
        linked.value = prefs.contains(KEY)
    }

    suspend fun send(text: String, language: String): Sent = withContext(Dispatchers.IO) {
        sending.withLock {
            val wish = Wish.of(text, language, BuildConfig.VERSION_NAME)
            // stored first: a crash or a power cut while sending doesn't lose it
            store((waiting() + wish).takeLast(MAX_WAITING))
            deliver(wish)
        }
    }

    /** Sends what couldn't be sent before. */
    suspend fun sendWaiting() {
        if (!available) return
        withContext(Dispatchers.IO) {
            sending.withLock {
                // the first failure ends it: the rest would fail the same way
                for (wish in waiting()) if (deliver(wish) == Sent.Later) break
            }
        }
    }

    private fun deliver(wish: Wish): Sent {
        val key = prefs.getString(KEY, null)
        val request = Request.Builder().url("$server/wish").post(wish.json().toString().toRequestBody(JSON))
        if (key != null) request.header("Authorization", "Bearer $key")
        val (code, body) = runCatching { Http.client.newCall(request.build()).execute().use { it.code to it.body.string() } }.getOrDefault(0 to "")
        val sent = outcome(code, body)
        if (sent != Sent.Later) store(waiting().filter { it.id != wish.id })
        // unlinked on the page: this TV is like any other again
        if (key != null && code == 201 && !isAuthor(body)) forget()
        return sent
    }

    /** Links this TV with a code from the statistics page. Null: linked; otherwise whether the code was wrong (true) or the server silent. */
    suspend fun link(code: String): Boolean? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$server/link").post(JSONObject().put("code", code).toString().toRequestBody(JSON)).build()
        val (status, body) = runCatching { Http.client.newCall(request).execute().use { it.code to it.body.string() } }.getOrDefault(0 to "")
        val key = if (status == 201) runCatching { JSONObject(body).getString("key") }.getOrNull() else null
        if (key == null) return@withContext status == 403
        prefs.edit().putString(KEY, key).apply()
        linked.value = true
        null
    }

    fun forget() {
        prefs.edit().remove(KEY).apply()
        linked.value = false
    }

    private fun waiting(): List<Wish> = Wish.list(prefs.getString(WAITING, null))
    private fun store(wishes: List<Wish>) = prefs.edit().putString(WAITING, Wish.text(wishes)).commit()

    private val JSON = "application/json".toMediaType()
    private const val KEY = "key"
    private const val WAITING = "waiting"
    private const val MAX_WAITING = 20
}
