package io.github.nindzyago.torrentodrive.engine

import android.content.Context
import org.json.JSONObject
import java.io.IOException

/** The Rust side: engine/src/android.rs. Every call answers with `{"ok": …}` or `{"error": "…"}`. */
internal object Native {
    init { System.loadLibrary("torrentodrive_engine") }

    @JvmStatic external fun start(context: Context, folder: String, cache: Long): String
    @JvmStatic external fun find(title: String): String
    @JvmStatic external fun addFile(torrent: ByteArray, title: String): String
    @JvmStatic external fun addLink(link: String, title: String): String
    @JvmStatic external fun status(hash: String): String
    @JvmStatic external fun preload(hash: String, file: Int): String
    @JvmStatic external fun stopPreload(hash: String): String
    @JvmStatic external fun url(hash: String, file: Int, name: String): String
    @JvmStatic external fun busy(): String
}

class EngineException(message: String) : IOException(message)

/** The answer's `ok`, or its error as an exception. */
internal fun answer(json: String): Any? = JSONObject(json).let {
    if (it.has("error")) throw EngineException(it.getString("error"))
    it.opt("ok").takeIf { ok -> ok != JSONObject.NULL }
}
