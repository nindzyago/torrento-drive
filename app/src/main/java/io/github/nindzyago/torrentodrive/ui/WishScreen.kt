package io.github.nindzyago.torrentodrive.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.VoiceWarmup
import io.github.nindzyago.torrentodrive.lang.AppLanguage
import io.github.nindzyago.torrentodrive.lang.Languages
import io.github.nindzyago.torrentodrive.wishes.Sent
import io.github.nindzyago.torrentodrive.wishes.Wish
import io.github.nindzyago.torrentodrive.wishes.Wishes
import kotlinx.coroutines.launch

private sealed interface WishStep {
    data object Listening : WishStep
    data object Review : WishStep
    data object Sending : WishStep
    data class Done(val sent: Sent) : WishStep
}

/** A wish for the app: say it, read what was heard, send it. Nothing leaves the device before Send. */
@Composable
fun WishScreen(warmup: VoiceWarmup, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<WishStep>(WishStep.Listening) }
    var text by remember { mutableStateOf("") }
    var language by remember { mutableStateOf(AppLanguage.current(context)) }

    // Back while adding to a wish keeps what was already said
    BackHandler(enabled = step == WishStep.Listening && text.isNotEmpty()) { step = WishStep.Review }

    when (val s = step) {
        WishStep.Listening -> ListeningScreen(
            warmup,
            onResult = {
                text = Wish.join(text, it)
                step = WishStep.Review
            },
            language = language.tag,
            ready = stringResource(R.string.wish_ready),
            showSearch = false,
        ) {
            // the arrows need a place to start from
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                Languages.all.forEach { l ->
                    TvButton("${l.flag}  ${l.name}", { language = l }, if (l == language) Modifier.focusRequester(focus) else Modifier, selected = l == language)
                }
            }
        }

        WishStep.Review, WishStep.Sending -> Centered {
            Text(stringResource(R.string.wish_review), fontSize = Type.Body, color = Palette.Muted)
            Spacer(Modifier.height(16.dp))
            Text(
                "«$text»",
                fontSize = if (text.length > 200) Type.Title else Type.Headline,
                fontWeight = FontWeight.SemiBold, color = Palette.Text, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 760.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(if (Wishes.linked.value) R.string.wish_what_author else R.string.wish_what),
                fontSize = Type.Caption, lineHeight = Type.CaptionLine, color = Palette.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 620.dp),
            )
            Spacer(Modifier.height(24.dp))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val sending = s == WishStep.Sending
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                TvButton(
                    stringResource(if (sending) R.string.wish_sending else R.string.wish_send),
                    {
                        if (step == WishStep.Review) {
                            step = WishStep.Sending
                            scope.launch { step = WishStep.Done(Wishes.send(text, language.tag)) }
                        }
                    },
                    Modifier.focusRequester(focus), primary = true, large = true,
                    sizedFor = listOf(stringResource(R.string.wish_send), stringResource(R.string.wish_sending)),
                )
                if (text.length < Wish.MAX_TEXT) TvButton(stringResource(R.string.wish_add), { if (!sending) step = WishStep.Listening }, large = true, icon = Icon.Mic)
                TvButton(
                    stringResource(R.string.wish_again),
                    {
                        if (!sending) {
                            text = ""
                            step = WishStep.Listening
                        }
                    },
                    large = true,
                )
            }
        }

        is WishStep.Done -> Centered {
            val sent = s.sent
            TvIcon(if (sent == Sent.Refused) Icon.Info else Icon.Check, if (sent == Sent.Refused) Palette.Warn else Palette.Good, 48.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(
                    when (sent) {
                        Sent.Later -> R.string.wish_later
                        Sent.Refused -> R.string.wish_refused
                        else -> R.string.wish_sent
                    },
                ),
                fontSize = Type.Headline, fontWeight = FontWeight.Bold, color = Palette.Text,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when (sent) {
                    is Sent.Issue -> stringResource(R.string.wish_sent_issue, sent.number)
                    Sent.ToAuthor -> stringResource(R.string.wish_sent_author)
                    Sent.Later -> stringResource(R.string.wish_later_why)
                    Sent.Refused -> stringResource(R.string.wish_refused_why)
                },
                fontSize = Type.Body, color = Palette.Muted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 620.dp),
            )
            Spacer(Modifier.height(24.dp))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            TvButton(stringResource(R.string.wish_close), onClose, Modifier.focusRequester(focus), primary = true, large = true)
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) { content() }
}
