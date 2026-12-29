package io.github.nindzyago.torrentodrive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.metrics.Metrics

/** Tells once about the anonymous counters. Nothing is sent before an answer; Back postpones it to the next launch. */
@Composable
internal fun MetricsNotice() {
    var open by remember { mutableStateOf(!postponed) }
    if (!open) return
    val ok = remember { FocusRequester() }
    Dialog({ postponed = true; open = false }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.width(620.dp).background(Palette.Surface, Radius.M).border(1.dp, Palette.Line, Radius.M).padding(28.dp)) {
            Text(stringResource(R.string.metrics_title), fontSize = Type.Title, fontWeight = FontWeight.Bold, color = Palette.Text)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.metrics_notice), fontSize = Type.Body, color = Palette.Text)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.metrics_what), fontSize = Type.Caption, color = Palette.Muted, lineHeight = Type.CaptionLine)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                TvButton(stringResource(R.string.metrics_ok), { Metrics.choose(true) }, Modifier.focusRequester(ok))
                TvButton(stringResource(R.string.metrics_off), { Metrics.choose(false) })
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { ok.requestFocus() } }
}

/** Until the app is started again. */
private var postponed = false
