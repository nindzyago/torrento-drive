package io.github.nindzyago.torrentodrive.engine

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import io.github.nindzyago.torrentodrive.trackers.TorrentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** [index] counts from 1 in the order files are shown; watch history keeps it. */
data class TorrentFile(val index: Int, val path: String, val length: Long) {
    val name: String get() = path.substringAfterLast('/')
    val isVideo: Boolean get() = name.substringAfterLast('.', "").lowercase() in VIDEO_EXT

    companion object {
        private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "m4v", "mov", "ts", "m2ts", "webm", "wmv", "mpg", "mpeg")
    }
}

/** What we show while a torrent opens and buffers. */
data class TorrentStats(
    val seeders: Int,
    val activePeers: Int,
    val totalPeers: Int,
    val speedBytes: Long,
    val preloaded: Long,
    val preloadSize: Long,
)

/** One answer of the engine about a torrent; [files] is empty until the file list is known. */
internal data class TorrentStatus(val files: List<TorrentFile>, val stats: TorrentStats, val error: String?) {
    companion object {
        fun from(json: JSONObject): TorrentStatus {
            val files = json.getJSONArray("files")
            return TorrentStatus(
                files = List(files.length()) { i ->
                    files.getJSONObject(i).let { TorrentFile(it.getInt("id"), it.getString("path"), it.getLong("len")) }
                },
                stats = TorrentStats(
                    seeders = json.getInt("seeders"),
                    activePeers = json.getInt("peers"),
                    totalPeers = json.getInt("seen"),
                    speedBytes = json.getLong("speed"),
                    preloaded = json.getLong("preloaded"),
                    preloadSize = json.getLong("preload_size"),
                ),
                error = if (json.isNull("error")) null else json.getString("error"),
            )
        }
    }
}

/**
 * The torrent engine (engine/, in Rust), running in this app's process. It keeps what is around the player's position
 * in memory and never writes films to disk. Starts by itself on the first call.
 */
class TorrentEngine(context: Context) {
    private val app = context.applicationContext

    private suspend fun <T> call(body: () -> T): T = withContext(Dispatchers.IO) {
        starting.withLock {
            if (!started) {
                answer(Native.start(app, File(app.noBackupFilesDir, "engine").path, cacheSize(totalMemory())))
                started = true
            }
        }
        body()
    }

    private fun totalMemory(): Long =
        ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem

    /** Opens a torrent in the background and returns its hash; see [awaitFiles]. */
    suspend fun add(source: TorrentSource, title: String): String = call {
        when (source) {
            is TorrentSource.Link -> answer(Native.addLink(source.uri, title))
            is TorrentSource.File -> answer(Native.addFile(source.bytes, title))
        } as String
    }

    /**
     * The torrent opened under [title] before, or null. It opens again without going back to the tracker for its
     * .torrent or magnet, so releases already started still open while the tracker is down.
     */
    suspend fun findByTitle(title: String): String? = call { answer(Native.find(title)) as String? }

    private suspend fun status(hash: String): TorrentStatus = call { TorrentStatus.from(answer(Native.status(hash)) as JSONObject) }

    /** Waits for the file list; [onStats] is called every second to show seeders and speed. */
    suspend fun awaitFiles(hash: String, onStats: (TorrentStats) -> Unit): List<TorrentFile> {
        var tick = 0
        while (true) {
            val status = status(hash)
            status.error?.let { throw EngineException(it) }
            if (tick++ % 4 == 0 || status.files.isNotEmpty()) onStats(status.stats)
            if (status.files.isNotEmpty()) return status.files
            delay(250)
        }
    }

    suspend fun stats(hash: String): TorrentStats = status(hash).stats

    /** Fills the cache with the start of a file; returns once it is full. Cancelling stops it. */
    suspend fun preload(hash: String, file: TorrentFile) {
        call { answer(Native.preload(hash, file.index)) }
        try {
            while (true) {
                val s = stats(hash)
                if (s.preloaded >= s.preloadSize) return // also when a player has taken over
                delay(250)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            withContext(NonCancellable) { runCatching { call { answer(Native.stopPreload(hash)) } } }
            throw e
        }
    }

    /** Address of a file for a player, ours or another app's. It works at once: reads wait for the data. */
    fun streamUrl(hash: String, file: TorrentFile): Uri = Uri.parse(answer(Native.url(hash, file.index, file.name)) as String)

    companion object {
        private val starting = Mutex()
        @Volatile private var started = false

        /** Whether a player is reading from the engine right now. */
        internal fun busy(): Boolean = started && runCatching { answer(Native.busy()) == true }.getOrDefault(false)

        /** Memory for films: 160 MB on a 2 GB box, more where there is more. Six tenths of it are what is ahead of the player. */
        internal fun cacheSize(totalMemory: Long): Long {
            val mb = 1024L * 1024
            return (totalMemory / 12).coerceIn(64 * mb, 384 * mb)
        }
    }
}
