package io.github.nindzyago.torrentodrive.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.engine.TorrentStats
import kotlinx.coroutines.delay

/** What the screen says while the start of the file is fetched. */
internal enum class LoadPhase { Connecting, Loading, Nobody }

/** Finding the first peers takes some seconds, so nobody there is only news after this long. */
internal const val PATIENCE_MS = 20_000L

/** [waited]: [PATIENCE_MS] have passed since the screen opened. */
internal fun loadPhase(st: TorrentStats?, waited: Boolean): LoadPhase = when {
    st == null -> LoadPhase.Connecting
    st.preloadSize > 0 && st.preloaded > 0 -> LoadPhase.Loading
    waited && st.seeders == 0 && st.activePeers == 0 -> LoadPhase.Nobody
    else -> LoadPhase.Connecting
}

/** Seconds until the start of the file is in, at the present speed; null while nothing comes in. */
internal fun secondsLeft(st: TorrentStats): Int? {
    val left = st.preloadSize - st.preloaded
    if (st.speedBytes <= 0 || left <= 0) return null
    return ((left + st.speedBytes - 1) / st.speedBytes).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

private val PosterHeight = 396.dp

/** The start of the file is being fetched; the player opens by itself. Every line has its place, so nothing moves between the phases. */
@Composable
internal fun LoadingScreen(s: Screen.Loading, onPlayNow: () -> Unit, onCancel: () -> Unit, onOthers: () -> Unit) {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(PATIENCE_MS)
        waited = true
    }
    val st = s.stats
    val phase = loadPhase(st, waited)
    val title = shortTitle(s.from.item.title)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(44.dp), verticalAlignment = Alignment.CenterVertically) {
        PosterImage(s.from.poster, title, 90.sp, Modifier.window(s.from.item.tracker).size(264.dp, PosterHeight).clip(Radius.M))
        Column(Modifier.weight(1f).height(PosterHeight).window(stringResource(R.string.loading_window))) {
            Heading(title, Type.Display, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            Text(fileLine(s), fontSize = Type.Body, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.Bottom) {
                when (phase) {
                    LoadPhase.Loading -> Heading("${(st!!.preloaded * 100 / st.preloadSize).coerceIn(0, 100)} %", 54.sp)
                    LoadPhase.Connecting -> Heading(stringResource(R.string.loading_searching), 30.sp)
                    LoadPhase.Nobody -> Heading(stringResource(R.string.loading_nobody), 30.sp, color = Palette.Warn)
                }
                Spacer(Modifier.weight(1f))
                if (phase == LoadPhase.Loading) secondsLeft(st!!)?.let { left ->
                    Text(
                        if (left < 60) stringResource(R.string.loading_starts_s, left) else stringResource(R.string.loading_starts_min, (left + 59) / 60),
                        fontSize = Type.Body, color = Palette.Text, maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Bar(if (phase == LoadPhase.Loading) (st!!.preloaded.toFloat() / st.preloadSize).coerceIn(0f, 1f) else null, moving = phase == LoadPhase.Connecting)
            Spacer(Modifier.height(10.dp))
            Text(
                when (phase) {
                    LoadPhase.Loading -> stringResource(R.string.loading_done_of, formatSize(st!!.preloaded), formatSize(st.preloadSize))
                    LoadPhase.Connecting -> stringResource(R.string.loading_searching_hint)
                    LoadPhase.Nobody -> stringResource(R.string.loading_nobody_hint)
                },
                fontSize = Type.Caption, lineHeight = Type.CaptionLine, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                // a zero means something only once the search had its time
                val known = st?.takeIf { phase != LoadPhase.Connecting || it.activePeers > 0 }
                val seeds = known?.seeders ?: 0
                Stat(known?.let { "${it.seeders}" } ?: "–", pluralStringResource(R.plurals.seeds_label, seeds), if (seeds > 0) seedColor(seeds) else Palette.Muted)
                Stat(known?.let { "${it.activePeers} / ${it.totalPeers}" } ?: "–", stringResource(R.string.loading_connected))
                Stat(known?.let { formatSpeed(it.speedBytes) } ?: "–", stringResource(R.string.speed_label))
            }
            Spacer(Modifier.weight(1f))
            Buttons(phase, onPlayNow, onCancel, onOthers)
        }
    }
}

/** "Episode 2 of 5 · 1080p · 4.4 GB": what is known of the file besides its name. */
@Composable
private fun fileLine(s: Screen.Loading): String {
    val files = s.from.files.orEmpty()
    return listOfNotNull(
        if (files.size > 1) stringResource(R.string.player_episode_of, files.indexOfFirst { it.index == s.file.index } + 1, files.size) else null,
        (qualityOf(s.file.name) ?: qualityOf(s.from.item.title))?.first,
        formatSize(s.file.length),
    ).joinToString(" · ")
}

@Composable
private fun Buttons(phase: LoadPhase, onPlayNow: () -> Unit, onCancel: () -> Unit, onOthers: () -> Unit) {
    val first = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    // with nothing to play yet the only thing to press is Cancel; the other button takes the focus when it can do something
    LaunchedEffect(phase) { (if (phase == LoadPhase.Connecting) cancel else first).requestFocus() }
    val watch = stringResource(R.string.watch_now)
    val others = stringResource(R.string.loading_others)
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
        TvButton(
            if (phase == LoadPhase.Nobody) others else watch,
            if (phase == LoadPhase.Nobody) onOthers else onPlayNow,
            Modifier.focusRequester(first),
            primary = true, large = true, icon = if (phase == LoadPhase.Nobody) Icon.Search else Icon.Play,
            sizedFor = listOf(watch, others), enabled = phase != LoadPhase.Connecting,
        )
        TvButton(stringResource(R.string.next_cancel), onCancel, Modifier.focusRequester(cancel), large = true)
    }
}

/** [progress] null: nothing to measure yet; then a part of the bar runs along while [moving]. */
@Composable
private fun Bar(progress: Float?, moving: Boolean) {
    Box(Modifier.fillMaxWidth().height(if (Style.windows) 20.dp else 10.dp).cells().clip(Radius.S).background(Palette.Text.copy(alpha = 0.16f))) {
        if (progress != null) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Palette.Accent, Radius.S))
        } else if (moving) {
            val run by rememberInfiniteTransition(label = "search").animateFloat(
                -1f, 3.4f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "run",
            )
            Box(Modifier.fillMaxWidth(0.3f).fillMaxHeight().graphicsLayer { translationX = run * size.width }.background(Palette.Accent, Radius.S))
        }
    }
}

@Composable
private fun Stat(value: String, label: String, color: Color = Palette.Text) {
    Column(Modifier.widthIn(min = 96.dp)) {
        Heading(value, Type.Headline, color = color)
        Text(label, fontSize = Type.Caption, color = Palette.Muted)
    }
}
