package io.github.nindzyago.torrentodrive.ui

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.KeyEvent as AndroidKey
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.ui.PlayerView
import androidx.compose.foundation.BorderStroke
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.BuildConfig
import io.github.nindzyago.torrentodrive.playback.LogEntry
import io.github.nindzyago.torrentodrive.playback.LogKind
import io.github.nindzyago.torrentodrive.playback.PatientLoading
import io.github.nindzyago.torrentodrive.playback.PlaybackLog
import io.github.nindzyago.torrentodrive.playback.Recovery
import io.github.nindzyago.torrentodrive.Progress
import io.github.nindzyago.torrentodrive.ExternalPlayer
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.engine.TorrentFile
import io.github.nindzyago.torrentodrive.engine.TorrentStats
import io.github.nindzyago.torrentodrive.metrics.Metrics
import io.github.nindzyago.torrentodrive.metrics.PlaybackWatch
import io.github.nindzyago.torrentodrive.wishes.Wishes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/** Show the "next episode" card this long before the end of an episode. */
private const val NEXT_CARD_MS = 20_000L
/** Start buffering the next episode this long before the end. */
private const val PRELOAD_NEXT_MS = 120_000L
private const val HIDE_CONTROLS_MS = 5_000L
private const val SEEK_STEP_MS = 10_000L
/** Waiting for data longer than this goes to the log. */
private const val LONG_WAIT_MS = 15_000L

/**
 * Renderers with FFmpeg in front for sound only: it decodes every common audio format the same way on any box.
 * Video stays with the hardware decoders (FFmpeg's would be software, far too slow for 1080p).
 */
@OptIn(UnstableApi::class)
private class FfmpegAudioFirst(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
        super.buildAudioRenderers(context, EXTENSION_RENDERER_MODE_OFF, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
    }
}

/**
 * Built-in player (Media3/ExoPlayer) for a torrent's video files: remembers the position of every episode,
 * switches episodes from the overlay, offers the next one near the end and plays it on its own.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun PlayerScreen(
    title: String,
    episodes: List<TorrentFile>,
    start: TorrentFile,
    streamUrl: (TorrentFile) -> Uri,
    savedProgress: (TorrentFile) -> Progress?,
    onProgress: (TorrentFile, Progress) -> Unit,
    onEpisodeStarted: (TorrentFile) -> Unit,
    preload: suspend (TorrentFile) -> Unit,
    stats: suspend () -> TorrentStats?,
    onExternal: (TorrentFile) -> Unit,
    /** Calls back once the microphone may be used, or the user has refused it. */
    askMic: (() -> Unit) -> Unit,
    /** The screen to say a wish on, over the paused film. */
    wish: @Composable (onClose: () -> Unit) -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    /** Another app can play the stream: without one, "Other player" would only end in a system error. */
    val hasExternal = remember { ExternalPlayer.available(context) }
    val player = remember {
        // audio goes through FFmpeg first: TV boxes often lack (or only pretend to have) decoders for AC3, E-AC3, DTS
        // and TrueHD, the usual sound of torrent releases, and play those tracks silently
        val renderers = FfmpegAudioFirst(context).setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderers, PatientLoading.sources(context)).setSeekBackIncrementMs(SEEK_STEP_MS).setSeekForwardIncrementMs(SEEK_STEP_MS).build()
    }

    var file by remember { mutableStateOf(start) }
    val index = episodes.indexOf(file)
    val prev = episodes.getOrNull(index - 1)
    val next = episodes.getOrNull(index + 1)

    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var resumedFrom by remember { mutableStateOf<Long?>(null) }
    var torrentStats by remember { mutableStateOf<TorrentStats?>(null) }

    var controls by remember { mutableStateOf(true) }
    /** Bumped on every key press: restarts the timer that hides the overlay. */
    var interaction by remember { mutableIntStateOf(0) }
    /** The viewer dismissed the "next episode" card for the current episode. */
    var nextDismissed by remember { mutableStateOf(false) }
    /** The audio and subtitles panel is open (it keeps the overlay on screen). */
    var tracksOpen by remember { mutableStateOf(false) }
    val log = remember { PlaybackLog(context) }
    val recovery = remember { Recovery() }
    /** Outlives the screen: an entry written on the way out must still reach the file. */
    val scope = remember { CoroutineScope(Dispatchers.IO) }
    /** The next attempt after an error, already on its way. */
    var retry by remember { mutableStateOf<Recovery.Step?>(null) }
    /** What the viewer did last: errors often follow a change of track or a seek. */
    var lastAction by remember { mutableStateOf("start" to System.currentTimeMillis()) }
    /** The panel was just closed: focus goes back to the button that opened it. */
    var backToTracks by remember { mutableStateOf(false) }
    /** A wish is being said over the paused film. */
    var wishOpen by remember { mutableStateOf(false) }
    /** The film was playing when the light bulb was pressed: it goes on afterwards. */
    var playAfterWish by remember { mutableStateOf(false) }
    var backToWish by remember { mutableStateOf(false) }
    /** OK brought up the overlay: its key-up must not reach the play button that now has focus. */
    var swallowOkUp by remember { mutableStateOf(false) }

    val watch = remember { PlaybackWatch(SystemClock::elapsedRealtime, Metrics::count) }
    fun formats() = PlaybackWatch.Formats(
        container = file.name.substringAfterLast('.', "").lowercase(),
        video = codec(player.currentTracks, C.TRACK_TYPE_VIDEO),
        audio = codec(player.currentTracks, C.TRACK_TYPE_AUDIO),
    )

    fun save() {
        val dur = player.duration
        if (dur > 0 && dur != C.TIME_UNSET) onProgress(file, Progress(player.currentPosition.coerceAtMost(dur), dur))
    }

    fun note(kind: LogKind, summary: String, details: List<String>) {
        val at = player.currentPosition
        val state = playbackState(context, player, lastAction, torrentStats)
        val film = listOf(title, file.name).distinct().joinToString(" · ")
        scope.launch { log.add(LogEntry(System.currentTimeMillis(), kind, film, at, summary, details + state)) }
    }

    fun switchTo(target: TorrentFile) {
        save()
        watch.end()
        file = target
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                watch.playing(isPlaying)
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
                if (state == Player.STATE_READY) watch.ready(formats())
            }
            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }
            override fun onPlayerError(e: PlaybackException) {
                val step = recovery.next(e.errorCode, player.currentPosition)
                val outcome = if (step == null) "gave up" else "trying again, skipping ${step.skipMs / 1000} s"
                note(
                    if (step == null) LogKind.Failed else LogKind.Retried,
                    "${e.errorCodeName.removePrefix("ERROR_CODE_")} · ${PlaybackLog.summary(e)}",
                    listOf(outcome) + PlaybackLog.causes(e),
                )
                if (step != null) retry = step else error = e.cause?.message ?: e.errorCodeName
                watch.error(e.errorCodeName, e.cause, formats(), shown = step == null)
            }
        }
        player.addListener(listener)
        onDispose {
            save()
            watch.end()
            player.removeListener(listener)
            player.release()
        }
    }

    // after an error the player is idle; prepare() goes on from where it stopped
    LaunchedEffect(retry) {
        val step = retry ?: return@LaunchedEffect
        delay(step.delayMs)
        if (step.skipMs > 0) player.seekTo(player.currentPosition + step.skipMs)
        player.prepare()
        retry = null
    }

    // a long wait for data goes to the log too: it is not an error, but the viewer sees the film stop
    val waiting = buffering && error == null && retry == null
    LaunchedEffect(waiting, file) {
        if (!waiting) return@LaunchedEffect
        delay(LONG_WAIT_MS)
        Metrics.count("stall")
        note(LogKind.Stall, "no data for ${LONG_WAIT_MS / 1000} s", emptyList())
    }

    // a new episode: load it, continue from the saved position, show the overlay for a moment
    LaunchedEffect(file) {
        error = null
        retry = null
        recovery.reset()
        ended = false
        nextDismissed = false
        val saved = savedProgress(file)?.takeIf { it.resumable }
        resumedFrom = saved?.positionMs
        player.setMediaItem(MediaItem.Builder().setUri(streamUrl(file)).setMediaId("${file.index}").build(), saved?.positionMs ?: 0L)
        player.prepare()
        player.play()
        onEpisodeStarted(file)
        controls = true
        interaction++
    }

    // poll the position; save it every few seconds
    LaunchedEffect(Unit) {
        var tick = 0
        while (isActive) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            buffered = player.bufferedPosition
            if (++tick % 10 == 0 && playing) save()
            delay(500)
        }
    }

    // torrent stats only while waiting for data
    LaunchedEffect(buffering) {
        while (buffering && isActive) {
            torrentStats = runCatching { stats() }.getOrNull()
            delay(1000)
        }
    }

    // warm up the next episode shortly before the end
    val remaining = if (duration > 0) duration - position else Long.MAX_VALUE
    val nearEnd = remaining < PRELOAD_NEXT_MS
    LaunchedEffect(file, nearEnd) {
        if (nearEnd && next != null) runCatching { preload(next) }
    }

    val nextCard = next != null && !nextDismissed && error == null && (ended || (duration > 0 && remaining <= NEXT_CARD_MS))
    LaunchedEffect(ended) {
        if (!ended) return@LaunchedEffect
        save()
        when {
            next != null && !nextDismissed -> switchTo(next)
            else -> onExit()
        }
    }

    LaunchedEffect(controls, interaction, playing, tracksOpen) {
        if (controls && playing && !tracksOpen) {
            delay(HIDE_CONTROLS_MS)
            controls = false
        }
    }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }
    val tracksFocus = remember { FocusRequester() }
    val tracksButtonFocus = remember { FocusRequester() }
    val wishFocus = remember { FocusRequester() }
    LaunchedEffect(controls, nextCard, error, tracksOpen, wishOpen) {
        if (wishOpen) return@LaunchedEffect // it has buttons of its own
        delay(50) // let the overlay compose before moving focus into it
        runCatching {
            when {
                error != null -> errorFocus.requestFocus()
                tracksOpen -> tracksFocus.requestFocus()
                nextCard && !controls -> nextFocus.requestFocus()
                controls && backToTracks -> tracksButtonFocus.requestFocus()
                controls && backToWish -> wishFocus.requestFocus()
                controls -> playFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        }
        backToTracks = false
        backToWish = false
    }

    fun back() {
        when {
            tracksOpen && error == null -> { tracksOpen = false; backToTracks = true }
            controls && error == null -> controls = false
            else -> onExit()
        }
    }

    fun openWish() {
        playAfterWish = player.playWhenReady
        player.pause()
        save()
        // the question about the microphone is asked over the film, not over an empty screen
        askMic { wishOpen = true }
    }

    fun closeWish() {
        wishOpen = false
        controls = true
        backToWish = true
        if (playAfterWish) player.play()
    }

    BackHandler { if (wishOpen) closeWish() else back() }

    fun seekBy(ms: Long) {
        watch.did("seek")
        player.seekTo((player.currentPosition + ms).coerceIn(0L, (duration - 1000).coerceAtLeast(0L)))
        position = player.currentPosition
        lastAction = "seek by ${ms / 1000} s" to System.currentTimeMillis()
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { ev ->
                // Back is handled here: with a button focused, Compose would spend it on moving focus instead
                if (ev.key.nativeKeyCode == AndroidKey.KEYCODE_BACK) {
                    if (ev.type == KeyEventType.KeyUp) back()
                    return@onPreviewKeyEvent true
                }
                val ok = ev.key.nativeKeyCode == AndroidKey.KEYCODE_DPAD_CENTER || ev.key.nativeKeyCode == AndroidKey.KEYCODE_ENTER
                if (ok && ev.type == KeyEventType.KeyUp && swallowOkUp) {
                    swallowOkUp = false
                    return@onPreviewKeyEvent true
                }
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interaction++
                when (ev.key.nativeKeyCode) {
                    // remote media keys work at any time
                    AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE, AndroidKey.KEYCODE_MEDIA_PLAY, AndroidKey.KEYCODE_MEDIA_PAUSE -> { togglePlay(); true }
                    AndroidKey.KEYCODE_MEDIA_NEXT, AndroidKey.KEYCODE_CHANNEL_UP -> { next?.let(::switchTo); true }
                    AndroidKey.KEYCODE_MEDIA_PREVIOUS, AndroidKey.KEYCODE_CHANNEL_DOWN -> { prev?.let(::switchTo); true }
                    AndroidKey.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(SEEK_STEP_MS * 3); true }
                    AndroidKey.KEYCODE_MEDIA_REWIND -> { seekBy(-SEEK_STEP_MS * 3); true }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .onKeyEvent { ev ->
                // with the overlay, the card or an error on screen the arrows move focus between their buttons
                if (ev.type != KeyEventType.KeyDown || controls || nextCard || error != null) return@onKeyEvent false
                when (ev.key.nativeKeyCode) {
                    // the first OK only brings up the overlay; pause is the second press, on the focused button
                    AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER -> { controls = true; swallowOkUp = true; true }
                    AndroidKey.KEYCODE_DPAD_LEFT -> { seekBy(-SEEK_STEP_MS); controls = true; true }
                    AndroidKey.KEYCODE_DPAD_RIGHT -> { seekBy(SEEK_STEP_MS); controls = true; true }
                    AndroidKey.KEYCODE_DPAD_UP, AndroidKey.KEYCODE_DPAD_DOWN -> { controls = true; true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if ((buffering || retry != null) && error == null) BufferingBadge(torrentStats, Modifier.align(Alignment.Center))

        AnimatedVisibility(controls && error == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Overlay(
                title = title,
                file = file,
                index = index,
                count = episodes.size,
                position = position,
                duration = duration,
                buffered = buffered,
                playing = playing,
                hasPrev = prev != null,
                hasNext = next != null,
                resumedFrom = resumedFrom,
                tracks = tracks,
                playFocus = playFocus,
                onSeek = ::seekBy,
                onTogglePlay = ::togglePlay,
                onPrev = { prev?.let(::switchTo) },
                onNext = { next?.let(::switchTo) },
                onFromStart = { player.seekTo(0); resumedFrom = null },
                tracksFocus = tracksButtonFocus,
                onTracks = { tracksOpen = true },
                wishFocus = wishFocus,
                onWish = if (Wishes.available) ::openWish else null,
                onExternal = if (hasExternal) { { save(); onExternal(file) } } else null,
            )
        }

        if (tracksOpen && error == null) {
            TracksPanel(
                audio = trackOptions(tracks, C.TRACK_TYPE_AUDIO),
                subs = trackOptions(tracks, C.TRACK_TYPE_TEXT),
                subsOff = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes,
                focus = tracksFocus,
                onPick = { type, option ->
                    val what = if (type == C.TRACK_TYPE_AUDIO) "sound" else "subtitles"
                    lastAction = "$what: ${option?.label ?: "off"}" to System.currentTimeMillis()
                    val name = if (type == C.TRACK_TYPE_AUDIO) "audio_track" else "subtitles"
                    watch.did(name)
                    Metrics.count("feature", "name" to name)
                    selectTrack(player, type, option)
                },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        if (nextCard && next != null) {
            NextEpisodeCard(
                next = next,
                number = index + 2,
                secondsLeft = if (ended) 0 else ((remaining + 999) / 1000).toInt(),
                focus = nextFocus,
                onPlay = { switchTo(next) },
                onCancel = { nextDismissed = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 42.dp, bottom = if (controls) 150.dp else 42.dp),
            )
        }

        error?.let { msg ->
            ErrorPanel(
                msg,
                errorFocus,
                onExternal = if (hasExternal) { { save(); onExternal(file) } } else null,
                // after an error the player is idle; prepare() tries the same file again from where it stopped
                onRetry = { save(); watch.did("retry"); error = null; recovery.reset(); player.prepare(); player.play() },
                onBack = onExit,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
    // beside the player's box and not in it: that one catches Back and the arrows before anything inside
    if (wishOpen) {
        Box(Modifier.fillMaxSize().background(Color(0xF20B0C10)).padding(horizontal = ScreenGutter, vertical = ScreenInset)) { wish(::closeWish) }
    }
}

@Composable
private fun Overlay(
    title: String,
    file: TorrentFile,
    index: Int,
    count: Int,
    position: Long,
    duration: Long,
    buffered: Long,
    playing: Boolean,
    hasPrev: Boolean,
    hasNext: Boolean,
    resumedFrom: Long?,
    tracks: Tracks,
    playFocus: FocusRequester,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onFromStart: () -> Unit,
    tracksFocus: FocusRequester,
    onTracks: () -> Unit,
    wishFocus: FocusRequester,
    /** Null when wishes can't be sent from this build. */
    onWish: (() -> Unit)?,
    /** Null when no other app can play video: the button is not shown. */
    onExternal: (() -> Unit)?,
) {
    Box(Modifier.fillMaxSize()) {
        // top: what is playing
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .padding(start = 44.dp, end = 44.dp, top = 28.dp, bottom = 40.dp),
        ) {
            Text(title, fontSize = Type.Caption, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (count > 1) {
                    Tag(stringResource(R.string.player_episode_of, index + 1, count), Palette.AccentSoft)
                    Spacer(Modifier.width(12.dp))
                }
                Heading(file.name, Type.Title)
            }
        }

        // bottom: progress and buttons
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = 44.dp, end = 44.dp, top = 52.dp, bottom = 28.dp),
        ) {
            SeekBar(position, duration, buffered, onSeek)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
                if (hasPrev) TvButton(stringResource(R.string.player_prev), onPrev, icon = Icon.Prev)
                TvButton(
                    stringResource(if (playing) R.string.player_pause else R.string.player_play),
                    onTogglePlay,
                    Modifier.focusRequester(playFocus),
                    primary = true,
                    icon = if (playing) Icon.Pause else Icon.Play,
                    // "Смотреть" is longer than "Пауза": the button keeps one width whichever it shows
                    sizedFor = listOf(stringResource(R.string.player_play), stringResource(R.string.player_pause)),
                )
                if (hasNext) TvButton(stringResource(R.string.player_next), onNext, icon = Icon.Next)
                if (resumedFrom != null) {
                    Text(stringResource(R.string.player_resumed, formatTime(resumedFrom)), fontSize = Type.Caption, color = Palette.Muted)
                    TvButton(stringResource(R.string.player_from_start), onFromStart)
                }
                Spacer(Modifier.weight(1f))
                // one button for the whole choice of sound and subtitles; it opens the panel on the right
                val audio = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
                val subs = trackOptions(tracks, C.TRACK_TYPE_TEXT)
                if (audio.size > 1 || subs.isNotEmpty()) {
                    TvButton(stringResource(R.string.player_tracks), onTracks, Modifier.focusRequester(tracksFocus))
                }
                if (onExternal != null) TvButton(stringResource(R.string.player_external), onExternal)
                if (onWish != null) TvIconButton(Icon.Bulb, stringResource(R.string.wish), onWish, Modifier.focusRequester(wishFocus))
            }
        }
    }
}

/** Progress bar; when focused, left/right seek and holding the button seeks faster. */
@Composable
private fun SeekBar(position: Long, duration: Long, buffered: Long, onSeek: (Long) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (focused) 8.dp else 5.dp)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val step = SEEK_STEP_MS * (1 + (ev.nativeKeyEvent.repeatCount / 5)).coerceAtMost(6)
                    when (ev.key.nativeKeyCode) {
                        AndroidKey.KEYCODE_DPAD_LEFT -> { onSeek(-step); true }
                        AndroidKey.KEYCODE_DPAD_RIGHT -> { onSeek(step); true }
                        else -> false
                    }
                }
                .focusable()
                .background(Palette.Glass, Radius.S)
                .then(if (focused) Modifier.border(1.dp, Palette.Accent, Radius.S) else Modifier)
                .cells(),
        ) {
            val total = duration.coerceAtLeast(1L).toFloat()
            Box(Modifier.fillMaxWidth((buffered / total).coerceIn(0f, 1f)).height(if (focused) 8.dp else 5.dp).background(Color(0x33FFFFFF), Radius.S))
            Box(Modifier.fillMaxWidth((position / total).coerceIn(0f, 1f)).height(if (focused) 8.dp else 5.dp).background(Palette.Accent, Radius.S))
        }
        Spacer(Modifier.height(8.dp))
        Row {
            Text(formatTime(position), fontSize = Type.Caption, color = Palette.Text)
            Spacer(Modifier.weight(1f))
            Text(if (duration > 0) "−" + formatTime(duration - position) + " · " + formatTime(duration) else "", fontSize = Type.Caption, color = Palette.Muted)
        }
    }
}

@Composable
private fun NextEpisodeCard(
    next: TorrentFile,
    number: Int,
    secondsLeft: Int,
    focus: FocusRequester,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(340.dp)
            .background(Color(0xF0181A20), Radius.M)
            .border(1.dp, Palette.Line, Radius.M)
            .padding(16.dp),
    ) {
        Text(stringResource(R.string.next_in, secondsLeft), fontSize = Type.Caption, color = Palette.AccentSoft)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.next_label, number, next.name), fontSize = Type.Body, fontWeight = FontWeight.SemiBold, color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
            TvButton(stringResource(R.string.next_play), onPlay, Modifier.focusRequester(focus), primary = true, icon = Icon.Next)
            TvButton(stringResource(R.string.next_cancel), onCancel)
        }
    }
}

@Composable
private fun BufferingBadge(stats: TorrentStats?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Color(0xCC0B0C10), Radius.M)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.player_buffering), fontSize = Type.Body, fontWeight = FontWeight.SemiBold, color = Palette.Text)
        stats?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                "${pluralStringResource(R.plurals.seeds_dot, it.seeders, it.seeders)} · ${formatSpeed(it.speedBytes)}",
                fontSize = Type.Caption,
                color = seedColor(it.seeders),
            )
        }
    }
}

@Composable
private fun ErrorPanel(
    message: String,
    focus: FocusRequester,
    onExternal: (() -> Unit)?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(520.dp)
            .background(Palette.Surface, Radius.M)
            .padding(24.dp),
    ) {
        Text(stringResource(R.string.player_error, message), fontSize = Type.Body, color = Palette.Text)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap)) {
            // the recommended way out goes first and takes focus: another player if there is one, otherwise try again
            if (onExternal != null) {
                TvButton(stringResource(R.string.player_external), onExternal, Modifier.focusRequester(focus), primary = true)
                TvButton(stringResource(R.string.try_again), onRetry)
            } else {
                TvButton(stringResource(R.string.try_again), onRetry, Modifier.focusRequester(focus), primary = true)
            }
            TvButton(stringResource(R.string.player_back), onBack)
        }
    }
}

/** The state around a problem, for the log: what was playing, how much was buffered, how the torrent and memory were. */
@OptIn(UnstableApi::class)
private fun playbackState(context: Context, player: ExoPlayer, lastAction: Pair<String, Long>, stats: TorrentStats?): List<String> {
    fun Format?.short() = this?.let {
        listOfNotNull(it.sampleMimeType, it.codecs, if (it.width > 0) "${it.width}x${it.height}" else null, if (it.channelCount > 0) "${it.channelCount} ch ${it.sampleRate} Hz" else null).joinToString(" ")
    } ?: "none"
    val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    val heap = Runtime.getRuntime()
    return listOfNotNull(
        "last action: ${lastAction.first}, ${(System.currentTimeMillis() - lastAction.second) / 1000} s before",
        "video: ${player.videoFormat.short()}",
        "sound: ${player.audioFormat.short()}",
        "buffered ahead: ${player.totalBufferedDuration / 1000} s",
        stats?.let { "torrent: ${it.seeders} seeders, ${it.activePeers} of ${it.totalPeers} peers, ${it.speedBytes / 1024} KB/s" },
        "memory: ${memory.availMem shr 20} of ${memory.totalMem shr 20} MB free${if (memory.lowMemory) ", low" else ""}; app heap ${(heap.totalMemory() - heap.freeMemory()) shr 20} of ${heap.maxMemory() shr 20} MB",
        "app ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MODEL}",
    )
}

/** One selectable audio or subtitle track. */
private data class TrackOption(val group: Tracks.Group, val track: Int, val label: String, val selected: Boolean)

@Composable
private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
    val fallback = stringResource(R.string.track_n)
    var n = 0
    return tracks.groups.filter { it.type == type }.flatMap { g ->
        (0 until g.length).filter(g::isTrackSupported).map { i ->
            n++
            val f = g.getTrackFormat(i)
            val language = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage }
            // surround sound is worth knowing when several dubs differ only in it
            val channels = when (f.channelCount) { 6 -> "5.1"; 8 -> "7.1"; else -> null }
            val name = listOfNotNull(f.label, language).distinct().joinToString(" · ").ifEmpty { fallback.format(n) }
            val label = listOfNotNull(name, channels).joinToString(" · ")
            TrackOption(g, i, label, g.isTrackSelected(i))
        }
    }
}

/** The short name of the format of the track in use, such as "hevc" or "ac3", for [Metrics]. */
private fun codec(tracks: Tracks, type: Int): String {
    val group = tracks.groups.firstOrNull { it.type == type && it.isSelected } ?: return "none"
    val track = (0 until group.length).firstOrNull(group::isTrackSelected) ?: return "none"
    return group.getTrackFormat(track).sampleMimeType.orEmpty().substringAfter('/')
}

/** Plays [option] of the tracks of [type]; null turns that type off (subtitles). */
private fun selectTrack(player: Player, type: Int, option: TrackOption?) {
    val params = player.trackSelectionParameters.buildUpon()
    if (option == null) {
        params.setTrackTypeDisabled(type, true)
    } else {
        params.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.track))
    }
    player.trackSelectionParameters = params.build()
}

/**
 * Audio and subtitles, picked from lists on the right of the screen; the choice applies at once and the panel stays
 * open, so both can be set in one go. Back closes it. Focus starts on the audio track that is playing.
 */
@Composable
private fun TracksPanel(
    audio: List<TrackOption>,
    subs: List<TrackOption>,
    subsOff: Boolean,
    focus: FocusRequester,
    onPick: (type: Int, option: TrackOption?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val subsSelected = !subsOff && subs.any { it.selected }
    // the row that gets focus: the playing audio track, else the selected subtitles, else the first row
    val focusKey: Any? = audio.firstOrNull { it.selected } ?: audio.firstOrNull() ?: subs.firstOrNull { it.selected && subsSelected }
    Column(
        modifier
            .fillMaxHeight()
            .width(440.dp)
            .background(Color(0xF2101116))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 40.dp),
    ) {
        if (audio.isNotEmpty()) {
            PanelHeader(stringResource(R.string.tracks_audio))
            audio.forEach { o ->
                TrackRow(o.label, o.selected, { onPick(C.TRACK_TYPE_AUDIO, o) }, if (o === focusKey) Modifier.focusRequester(focus) else Modifier)
            }
        }
        if (subs.isNotEmpty()) {
            if (audio.isNotEmpty()) Spacer(Modifier.height(24.dp))
            PanelHeader(stringResource(R.string.tracks_subs))
            TrackRow(stringResource(R.string.tracks_subs_off), !subsSelected, { onPick(C.TRACK_TYPE_TEXT, null) }, if (focusKey == null) Modifier.focusRequester(focus) else Modifier)
            subs.forEach { o ->
                TrackRow(o.label, subsSelected && o.selected, { onPick(C.TRACK_TYPE_TEXT, o) }, if (o === focusKey) Modifier.focusRequester(focus) else Modifier)
            }
        }
    }
}

@Composable
private fun PanelHeader(text: String) {
    Text(text.uppercase(), fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Muted, letterSpacing = 1.sp, modifier = Modifier.padding(start = 14.dp, bottom = 8.dp))
}

/** A row of the tracks panel: a check mark on the one playing. Full width, so it does not grow when focused. */
@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        shape = ButtonDefaults.shape(Radius.Row),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        colors = ButtonDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = if (selected) Palette.Text else Palette.Muted,
            focusedContainerColor = Palette.Accent,
            focusedContentColor = Palette.OnAccent,
        ),
        border = ButtonDefaults.border(border = Border(BorderStroke(0.dp, Color.Transparent))),
        scale = ButtonDefaults.scale(focusedScale = 1f),
    ) {
        Box(Modifier.width(28.dp)) { if (selected) TvIcon(Icon.Check, LocalContentColor.current, 18.dp) }
        Text(label, fontSize = Type.Body, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

internal fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
