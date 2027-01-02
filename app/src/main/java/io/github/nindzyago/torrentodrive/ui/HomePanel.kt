package io.github.nindzyago.torrentodrive.ui

import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.trackers.TorrentItem

/** How far the panel sticks out to the left of the content: its own padding plus the tab pill's. */
private val PanelBleed = 24.dp

/** Rounded only on the left: on the right the panel runs off the screen edge. */
private val PanelShape get() = RoundedCornerShape(
    topStart = Radius.L.topStart,
    bottomStart = Radius.L.bottomStart,
    topEnd = CornerSize(0.dp),
    bottomEnd = CornerSize(0.dp),
)

internal fun itemKey(item: TorrentItem) = "${item.trackerId}:${item.link}"

/**
 * The bottom of the search screen: collapsed to "Continue watching"; when focus comes to it,
 * the panel slides up from below with the cards.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ContinuePanel(empty: Boolean, content: @Composable (firstCard: FocusRequester) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val firstCard = remember { FocusRequester() }
    val handle = remember { FocusRequester() }
    Column(
        Modifier
            .onFocusChanged { open = it.hasFocus }
            // the panel's padding plus the handle's pill sticks out to the left so the title lines up with the content's edge;
            // on the right the panel runs to the screen edge, so its cards scroll out under the edge instead of stopping short of it
            .layout { measurable, constraints ->
                val left = PanelBleed.roundToPx()
                val width = constraints.maxWidth + left + ScreenGutter.roundToPx()
                val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-left, 0) }
            }
            .background(if (open) Palette.Bg.copy(alpha = 0.82f) else Color.Transparent, PanelShape)
            .then(if (Style.windows) Modifier.border(FocusRing.width, if (open) Palette.Accent else Palette.Line, PanelShape) else Modifier)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        PanelHandle(
            Modifier.focusRequester(handle).focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            },
            stringResource(R.string.continue_watching),
            open,
        ) { if (!empty) runCatching { firstCard.requestFocus() } }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(expandFrom = Alignment.Top) + slideInVertically { it } + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Top) + slideOutVertically { it } + fadeOut(),
        ) {
            // Up from any card goes back to the handle, not to whatever sits above it on the screen
            Column(Modifier.focusProperties { exit = { if (it == FocusDirection.Up) handle else FocusRequester.Default } }.focusGroup()) {
                Spacer(Modifier.height(12.dp))
                if (empty) {
                    Text(stringResource(R.string.history_empty), fontSize = Type.Caption, color = Palette.Muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                } else {
                    content(firstCard)
                }
            }
        }
    }
}

@Composable
private fun PanelHandle(modifier: Modifier, label: String, open: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .focusGlow(focused, Radius.Button)
            .clip(Radius.Button)
            .background(if (focused) Palette.Accent else if (open) Palette.Glass else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(label, if (focused) Palette.OnAccent else Palette.Text)
        Spacer(Modifier.width(8.dp))
        TvIcon(if (open) Icon.ChevronDown else Icon.ChevronUp, if (focused) Palette.OnAccent else Palette.Text, 16.dp)
    }
}

/** A tracker's size string in the UI language: "14.29 GB" → "14,29 ГБ" in Russian (design review R19). */
internal fun localSize(size: String, language: String): String {
    if (language != "ru") return size
    val m = Regex("""^(\d+)(?:[.,](\d+))?\s*(TB|GB|MB|KB|B)$""", RegexOption.IGNORE_CASE).matchEntire(size.trim()) ?: return size
    val (whole, fraction, unit) = m.destructured
    val ru = mapOf("TB" to "ТБ", "GB" to "ГБ", "MB" to "МБ", "KB" to "КБ", "B" to "Б")[unit.uppercase()] ?: unit
    return if (fraction.isEmpty()) "$whole $ru" else "$whole,$fraction $ru"
}

@Composable
internal fun trackerSize(size: String): String =
    localSize(size, LocalConfiguration.current.locales[0].language)
