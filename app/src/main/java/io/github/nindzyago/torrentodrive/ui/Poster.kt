package io.github.nindzyago.torrentodrive.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Torrent posters: memory (LRU) + disk (cacheDir/posters). Whole posters are downscaled to ~480 px, plenty for a TV box;
 * a card gets only the part it shows, at its own size, so all the cards of a tab fit in memory.
 */
object Posters {
    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
    }

    /** Decoding takes a core for a while: on a box with four, no more than two at a time, the rest is for the screen. */
    private val decoding = Dispatchers.IO.limitedParallelism(2)

    private fun key(url: String, card: IntSize?) = if (card == null) url else "$url@${card.width}x${card.height}"

    fun cached(url: String, card: IntSize? = null): ImageBitmap? = memory.get(key(url, card))

    suspend fun load(context: Context, url: String, card: IntSize? = null): ImageBitmap? = cached(url, card) ?: runCatching {
        val file = withContext(Dispatchers.IO) { file(context, url) } ?: return null
        withContext(decoding) { decode(file, card) }?.also { memory.put(key(url, card), it) }
    }.getOrNull()

    private fun file(context: Context, url: String): File? {
        val dir = File(context.cacheDir, "posters").apply { mkdirs() }
        val file = File(dir, sha1(url))
        if (!file.exists()) {
            Http.trackers.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                file.writeBytes(resp.body.bytes())
            }
        }
        return file
    }

    private fun decode(file: File, card: IntSize?): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val sample = if (card == null) sampleFor(bounds.outWidth, bounds.outHeight) else sampleFor(bounds.outWidth, bounds.outHeight, card)
        val whole = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (card == null) return whole.asImageBitmap()
        val cut = cardCrop(whole.width, whole.height, card)
        val scale = card.width.toFloat() / cut.width
        // never enlarged: a small poster is stretched while drawing, as before
        val matrix = if (scale < 1f) Matrix().apply { setScale(scale, scale) } else null
        return Bitmap.createBitmap(whole, cut.left, cut.top, cut.width, cut.height, matrix, true).asImageBitmap()
    }

    /** The largest power of two that keeps the longer side of a whole poster at [MAX_SIDE] or more. */
    internal fun sampleFor(width: Int, height: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= MAX_SIDE || height / (sample * 2) >= MAX_SIDE) sample *= 2
        return sample
    }

    /** The largest power of two that still leaves enough pixels to fill [card]. */
    internal fun sampleFor(width: Int, height: Int, card: IntSize): Int {
        var sample = 1
        while (width / (sample * 2) >= card.width && height / (sample * 2) >= card.height) sample *= 2
        return sample
    }

    /** The part of a poster a card shows: its proportions, from the top, centred across (ContentScale.Crop, TopCenter). */
    internal fun cardCrop(width: Int, height: Int, card: IntSize): IntRect {
        val byWidth = (width.toLong() * card.height / card.width).toInt()
        if (byWidth <= height) return IntRect(0, 0, width, byWidth.coerceAtLeast(1))
        val w = (height.toLong() * card.width / card.height).toInt().coerceIn(1, width)
        val left = (width - w) / 2
        return IntRect(left, 0, left + w, height)
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private const val MAX_SIDE = 480

    /** About 120 cards; the 40 whole posters kept before took twice as much. */
    private const val MEMORY_BYTES = 24 * 1024 * 1024
}

/**
 * Torrent poster; until it loads (or if none is found), a colored placeholder with the title's first letter.
 * [card]: the size it is shown at, if that is a small card; then only that part of the picture is kept in memory.
 */
@Composable
fun PosterImage(url: String?, title: String, letterSize: TextUnit, modifier: Modifier = Modifier, card: DpSize? = null) {
    val context = LocalContext.current
    val px = card?.let { with(LocalDensity.current) { IntSize(it.width.roundToPx(), it.height.roundToPx()) } }
    var image by remember(url) { mutableStateOf(url?.let { Posters.cached(it, px) }) }
    LaunchedEffect(url) { if (url != null && image == null) image = Posters.load(context, url, px) }
    Box(modifier.background(posterBrush(title))) {
        val img = image
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                title.take(1).uppercase(),
                fontSize = letterSize,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.18f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/** Placeholder color, distinct per title. */
fun posterBrush(title: String): Brush {
    val hues = listOf(0xFF2B3D5C, 0xFF5C3A2B, 0xFF3B2B5C, 0xFF2B5C4A, 0xFF5C2B45, 0xFF4A5C2B)
    val c = Color(hues[(title.hashCode() and 0x7fffffff) % hues.size])
    return Brush.linearGradient(listOf(c, Color(0xFF0F1219)))
}
