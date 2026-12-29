package io.github.nindzyago.torrentodrive.wishes

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One wish. [id] is made up for each, so that sending it again doesn't store it twice; it says nothing about the device. */
internal data class Wish(val id: String, val text: String, val lang: String, val version: String) {
    fun json(): JSONObject = JSONObject().put("id", id).put("text", text).put("lang", lang).put("version", version)

    companion object {
        /** As much as the server takes. */
        const val MAX_TEXT = 500

        fun of(text: String, lang: String, version: String) = Wish(UUID.randomUUID().toString(), text.take(MAX_TEXT).trim(), lang, version)

        /** What was said before plus what was added, as separate sentences. */
        fun join(before: String, added: String): String {
            val more = added.trim().replaceFirstChar(Char::uppercase)
            val start = before.trim()
            return when {
                start.isEmpty() -> more
                more.isEmpty() -> start
                start.last() in ".!?…" -> "$start $more"
                else -> "$start. $more"
            }.take(MAX_TEXT)
        }

        fun text(wishes: List<Wish>): String = JSONArray(wishes.map(Wish::json)).toString()

        fun list(text: String?): List<Wish> = runCatching {
            val all = JSONArray(text ?: "[]")
            List(all.length()) { i -> all.getJSONObject(i).run { Wish(getString("id"), getString("text"), getString("lang"), getString("version")) } }
        }.getOrDefault(emptyList())
    }
}

/** What the server's answer means. Only "this isn't a wish" is final; a limit, an old server or no connection are tried again later. */
internal fun outcome(status: Int, body: String): Sent = when (status) {
    201 -> runCatching { JSONObject(body).optInt("issue") }.getOrDefault(0).let { if (it > 0) Sent.Issue(it) else Sent.ToAuthor }
    400 -> Sent.Refused
    else -> Sent.Later
}

/** Whether the server took the wish as the author's; an answer that can't be read doesn't unlink the TV. */
internal fun isAuthor(body: String): Boolean = runCatching { JSONObject(body).optBoolean("author", true) }.getOrDefault(true)
