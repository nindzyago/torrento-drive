package io.github.nindzyago.torrentodrive.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.ApkInstaller
import io.github.nindzyago.torrentodrive.CatalogKind
import io.github.nindzyago.torrentodrive.CatalogSwitches
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.SectionSwitches
import io.github.nindzyago.torrentodrive.connection.ByeDpi
import io.github.nindzyago.torrentodrive.connection.Connection
import io.github.nindzyago.torrentodrive.connection.ConnectionMethods
import io.github.nindzyago.torrentodrive.connection.Diagnostics
import io.github.nindzyago.torrentodrive.lang.AppLanguage
import io.github.nindzyago.torrentodrive.lang.LanguageWords
import io.github.nindzyago.torrentodrive.lang.Languages
import io.github.nindzyago.torrentodrive.metrics.Metrics
import io.github.nindzyago.torrentodrive.playback.LogEntry
import io.github.nindzyago.torrentodrive.playback.LogKind
import io.github.nindzyago.torrentodrive.playback.PlaybackLog
import io.github.nindzyago.torrentodrive.trackers.TrackerProvider
import io.github.nindzyago.torrentodrive.trackers.TrackerSwitches
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Section(val title: Int) {
    Connection(R.string.settings_connection),
    Trackers(R.string.trackers),
    Home(R.string.settings_home),
    Look(R.string.settings_look),
    Language(R.string.settings_language),
    Log(R.string.settings_log),
    About(R.string.settings_about),
}

/** Settings: sections on the left (focusing one opens it), the section itself on the right. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsScreen(
    trackers: List<TrackerProvider>,
    switches: TrackerSwitches,
    sectionSwitches: SectionSwitches,
    catalogSwitches: CatalogSwitches,
    onSignOut: (TrackerProvider) -> Unit,
    update: UpdateState?,
    onUpdate: () -> Unit,
    onCheckUpdates: suspend () -> Boolean,
) {
    val context = LocalContext.current
    var section by remember { mutableStateOf(Section.Connection) }
    val focus = remember { Section.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) { runCatching { focus.getValue(Section.Connection).requestFocus() } }
    val language = remember { AppLanguage.current(context) }

    Column(Modifier.fillMaxSize()) {
        Heading(stringResource(R.string.settings), Type.Headline)
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxSize()) {
            // coming back from the right side lands on the open section, not on whichever item is nearest
            Column(
                Modifier.width(210.dp).fillMaxHeight().window().focusProperties { enter = { focus.getValue(section) } }.focusGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                @Composable
                fun item(s: Section, icon: Icon?, emoji: String?, dot: Color? = null) =
                    NavItem(icon, emoji, stringResource(s.title), section == s, Modifier.focusRequester(focus.getValue(s)), dot) { section = s }
                item(Section.Connection, Icon.Globe, null)
                item(Section.Trackers, Icon.Search, null)
                item(Section.Home, Icon.Grid, null)
                item(Section.Look, Icon.Contrast, null)
                item(Section.Language, null, language.flag)
                item(Section.Log, Icon.Play, null)
                item(Section.About, Icon.Info, null)
            }
            Spacer(Modifier.width(36.dp))
            Column(
                Modifier.weight(1f).fillMaxHeight().window().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (section) {
                    Section.Connection -> ConnectionSection(trackers)
                    Section.Trackers -> TrackersSection(trackers, switches, onSignOut)
                    Section.Home -> {
                        CatalogSection(trackers.filter(switches::isOn), sectionSwitches, catalogSwitches)
                        ShelfSections(trackers.filter(switches::isOn), sectionSwitches)
                    }
                    Section.Look -> LookSection()
                    Section.Language -> LanguageSection()
                    Section.Log -> LogSection()
                    Section.About -> AboutSection(update, onUpdate, onCheckUpdates)
                }
            }
        }
    }
}

/** A section in the left column: focusing it is enough to open it. */
@Composable
private fun NavItem(
    icon: Icon?,
    emoji: String?,
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    dot: Color? = null,
    onFocus: () -> Unit,
) {
    val shape = Radius.M
    Surface(
        onClick = onFocus,
        modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.Glass else Color.Transparent,
            contentColor = if (selected) Palette.Text else Palette.Muted,
            focusedContainerColor = Palette.SurfaceHi,
            focusedContentColor = Palette.Text,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, if (selected) Palette.Line else Color.Transparent), shape = shape),
            focusedBorder = Border(FocusRing, shape = shape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                if (icon != null) TvIcon(icon, if (selected) Palette.Text else Palette.Muted, 18.dp)
                else Text(emoji.orEmpty(), fontSize = Type.Body)
            }
            Spacer(Modifier.width(16.dp))
            Text(title, fontSize = Type.Body, fontWeight = FontWeight.Medium, color = if (selected) Palette.Text else Palette.Muted)
            if (dot != null) {
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(7.dp).background(dot, CircleShape))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String? = null) {
    Heading(title, Type.Title)
    if (subtitle != null) Text(subtitle, fontSize = Type.Caption, color = Palette.Muted, lineHeight = Type.CaptionLine, modifier = Modifier.width(560.dp))
    Spacer(Modifier.height(4.dp))
}

/** A choice among several: a card with a round mark, a title (with an optional badge) and a description. */
@Composable
private fun RadioCard(title: String, description: String?, selected: Boolean, badge: String? = null, font: FontFamily? = null, onClick: () -> Unit) {
    TvCard(onClick, Modifier.fillMaxWidth(), wide = true) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
            RadioMark(selected, if (Style.windows) Modifier else Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = Type.Body, fontFamily = font, fontWeight = FontWeight.SemiBold, color = Palette.Text)
                    if (badge != null) {
                        Spacer(Modifier.width(8.dp))
                        Tag(badge, if (selected) Palette.AccentSoft else Palette.Muted)
                    }
                }
                if (description != null) Text(description, fontSize = Type.Caption, color = Palette.Muted, lineHeight = Type.CaptionLine)
            }
        }
    }
}

@Composable
private fun ConnectionSection(trackers: List<TrackerProvider>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chosen by Connection.chosen
    val active by Connection.active
    val checking by Connection.checking
    val diagnosing by Diagnostics.running
    var showDiagnostics by remember { mutableStateOf(false) }
    fun choose(id: String) = scope.launch { Connection.choose(context, id, trackers) }

    SectionHeader(stringResource(R.string.connection_title), stringResource(R.string.connection_subtitle))
    RadioCard(
        stringResource(R.string.connection_auto), stringResource(R.string.connection_auto_hint),
        chosen == Connection.AUTO, badge = stringResource(R.string.connection_recommended),
    ) { choose(Connection.AUTO) }
    ConnectionMethods.all.forEach { m ->
        RadioCard(stringResource(m.title), stringResource(m.description), chosen == m.id, m.badge) { choose(m.id) }
    }
    Spacer(Modifier.height(4.dp))
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val caption = when {
                checking -> stringResource(R.string.connection_checking)
                active != null -> stringResource(R.string.connection_check) + " · " +
                    stringResource(R.string.connection_in_use, stringResource(active!!.title))
                else -> stringResource(R.string.connection_check)
            }
            Text(caption.uppercase(), fontSize = Type.Caption, fontWeight = FontWeight.Medium, color = Palette.Muted, letterSpacing = 1.sp)
            Spacer(Modifier.weight(1f))
            TvButton(stringResource(R.string.diagnostics), {
                if (!checking && !diagnosing) {
                    showDiagnostics = true
                    scope.launch { Connection.diagnose(context, trackers) }
                }
            })
            Spacer(Modifier.width(ButtonGap))
            TvButton(stringResource(R.string.connection_check_again), { if (!checking && !diagnosing) scope.launch { Connection.check(context, trackers) } })
        }
        trackers.forEach { t -> ReachLine(t) }
    }
    if (showDiagnostics) DiagnosticsDialog { showDiagnostics = false }
}

/**
 * The connection diagnostics, full screen so that one photo of the TV holds the whole report:
 * a column per tracker, a line per step.
 */
@Composable
private fun DiagnosticsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val running by Diagnostics.running
    val progress by Diagnostics.progress
    val report by Diagnostics.report
    val close = remember { FocusRequester() }
    val header = remember {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        "Torrento Drive $version · byedpi ${ByeDpi.VERSION} · " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date())
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Palette.Bg).padding(horizontal = 40.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Heading(stringResource(R.string.diagnostics_title), Type.Title)
                    Text(header, fontSize = 11.sp, color = Palette.Muted)
                }
                TvButton(stringResource(R.string.diagnostics_close), onClose, Modifier.focusRequester(close))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (running) progress else stringResource(R.string.diagnostics_hint),
                fontSize = 12.sp, color = if (running) Palette.AccentSoft else Palette.Muted,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                report.orEmpty().forEach { tracker ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("${tracker.name} · ${tracker.host}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)
                        tracker.lines.forEach { line ->
                            Row {
                                val dot = when (line.ok) {
                                    true -> Palette.Good
                                    false -> Palette.Accent
                                    null -> Palette.Muted
                                }
                                Box(Modifier.padding(top = 5.dp).size(7.dp).background(dot, CircleShape))
                                Spacer(Modifier.width(9.dp))
                                Column {
                                    Text(line.label, fontSize = 10.sp, color = Palette.Muted, fontFamily = FontFamily.Monospace, lineHeight = 13.sp, maxLines = 1)
                                    Text(line.text, fontSize = 12.sp, color = Palette.Text, lineHeight = 15.sp, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
}

/** One tracker's line from the last connection check: a colored dot, the name, how it opens. */
@Composable
private fun ReachLine(tracker: TrackerProvider) {
    val r = Connection.reach[tracker.id]
    val (color, text) = when {
        r == null -> Palette.Muted to stringResource(R.string.reach_unknown)
        r.method == null -> Palette.Accent to stringResource(R.string.reach_failed)
        else -> Palette.Good to stringResource(R.string.reach_ok, stringResource(r.method.title), r.millis.toInt())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(12.dp))
        Text(tracker.name, fontSize = Type.Caption, fontWeight = FontWeight.Medium, color = Palette.Text, modifier = Modifier.width(96.dp))
        Text(text, fontSize = Type.Caption, color = Palette.Muted)
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.Glass, Radius.M)
            .border(1.dp, Palette.Line, Radius.M)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun TrackersSection(trackers: List<TrackerProvider>, switches: TrackerSwitches, onSignOut: (TrackerProvider) -> Unit) {
    SectionHeader(stringResource(R.string.trackers), stringResource(R.string.trackers_subtitle))
    trackers.forEach { t ->
        val on = switches.isOn(t)
        Row(
            Modifier
                .fillMaxWidth()
                .background(Palette.Surface, Radius.M)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(on) { switches.toggle(t) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(t.name, fontSize = Type.Body, fontWeight = FontWeight.SemiBold, color = if (on) Palette.Text else Palette.Muted)
                val login = when {
                    !t.requiresSignIn -> stringResource(R.string.tracker_no_login)
                    t.isSignedIn -> stringResource(R.string.tracker_connected)
                    else -> stringResource(R.string.tracker_not_connected)
                }
                Text(if (on) login else stringResource(R.string.tracker_off), fontSize = Type.Caption, color = Palette.Muted)
            }
            if (t.requiresSignIn) {
                if (t.isSignedIn) TvButton(stringResource(R.string.sign_out), { onSignOut(t) })
                else TvButton(stringResource(R.string.sign_in_on_site), t::startSignIn, primary = true)
            }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, Palette.Line, Radius.M)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvIcon(Icon.Plus, Palette.Muted, 15.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(stringResource(R.string.add_tracker), fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Text)
            Text(stringResource(R.string.add_tracker_hint), fontSize = Type.Caption, color = Palette.Muted)
        }
    }
}

/** Which screens stand beside Search, and which trackers' sections each is made of. */
@Composable
private fun CatalogSection(trackers: List<TrackerProvider>, sections: SectionSwitches, switches: CatalogSwitches) {
    SectionHeader(stringResource(R.string.settings_home), stringResource(R.string.settings_home_hint))
    CatalogKind.entries.forEach { kind ->
        val on = switches.isOn(kind)
        Row(
            Modifier
                .fillMaxWidth()
                .background(Palette.Surface, Radius.M)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(on) { switches.toggle(kind) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(kind.title), fontSize = Type.Body, fontWeight = FontWeight.SemiBold, color = if (on) Palette.Text else Palette.Muted)
                val from = trackers.mapNotNull { t ->
                    t.sections.filter { sections.isOn(t, it) && CatalogKind.of(it) == kind }.takeIf { it.isNotEmpty() }
                        ?.let { s -> t.name + ": " + s.joinToString(", ") { it.title } }
                }
                Text(
                    if (from.isEmpty()) stringResource(R.string.settings_home_nothing) else from.joinToString(" · "),
                    fontSize = Type.Caption, color = Palette.Muted, lineHeight = Type.CaptionLine,
                )
            }
        }
    }
}

/** Which sections of each tracker the catalogue is made of. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfSections(trackers: List<TrackerProvider>, switches: SectionSwitches) {
    val withShelves = trackers.filter { it.sections.isNotEmpty() || it.requiresSignIn }
    if (withShelves.isEmpty()) return
    Spacer(Modifier.height(16.dp))
    SectionHeader(stringResource(R.string.settings_sections))
    withShelves.forEach { t ->
        Text(stringResource(R.string.settings_sections_hint, t.name), fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Muted)
        if (t.sections.isEmpty()) {
            Text(stringResource(R.string.settings_sections_later, t.name), fontSize = Type.Caption, color = Palette.Muted)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ButtonGap), verticalArrangement = Arrangement.spacedBy(ButtonGap), modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                t.sections.forEach { s -> TvButton(s.title, { switches.toggle(t, s) }, selected = switches.isOn(t, s)) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** On/off switch that takes focus like a button. */
@Composable
private fun Switch(on: Boolean, onToggle: () -> Unit) {
    val shape = if (Style.windows) Radius.Button else CircleShape
    Surface(
        onClick = onToggle,
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Palette.SurfaceHi),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Palette.Accent), shape = shape)),
    ) {
        SwitchMark(on, Modifier.padding(4.dp))
    }
}

/** The theme and the typeface; what is picked is seen at once. */
@Composable
private fun LookSection() {
    val context = LocalContext.current
    SectionHeader(stringResource(R.string.look_theme))
    Look.entries.forEach { l ->
        RadioCard(stringResource(l.title), stringResource(l.about), Style.look == l, font = l.face.headingFamily) { Style.choose(context, l) }
    }
    Spacer(Modifier.height(8.dp))
    SectionHeader(stringResource(R.string.look_font))
    RadioCard(stringResource(R.string.look_font_auto, Style.look.face.title), null, Style.chosenFace == null) { Style.choose(context, null as Face?) }
    Face.entries.forEach { f -> RadioCard(f.title, null, Style.chosenFace == f, font = f.headingFamily) { Style.choose(context, f) } }
}

@Composable
private fun LanguageSection() {
    val context = LocalContext.current
    val chosen = remember { AppLanguage.chosen(context) }
    val auto = remember { AppLanguage.auto() }
    fun pick(language: LanguageWords?) {
        if (language == chosen) return
        AppLanguage.choose(context, language)
        (context as? Activity)?.let(::restart)
    }
    SectionHeader(stringResource(R.string.settings_language))
    RadioCard("${auto.flag}  " + stringResource(R.string.language_auto, auto.name), null, chosen == null) { pick(null) }
    Languages.all.forEach { l -> RadioCard("${l.flag}  ${l.name}", null, chosen == l) { pick(l) } }
}

/** Starts the app over in the new language, as if just opened: no menus, focus on the voice button. */
private fun restart(activity: Activity) {
    activity.startActivity(
        Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
    )
    @Suppress("DEPRECATION")
    activity.overridePendingTransition(0, 0)
}

/** Playback problems, newest first; OK on one opens its details. */
@Composable
private fun LogSection() {
    val context = LocalContext.current
    val log = remember { PlaybackLog(context) }
    var entries by remember { mutableStateOf(log.entries()) }
    var open by remember { mutableStateOf<LogEntry?>(null) }
    val time = remember { java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US) }
    SectionHeader(stringResource(R.string.settings_log), stringResource(if (entries.isEmpty()) R.string.log_empty else R.string.log_hint))
    entries.forEach { e ->
        TvCard({ open = if (open == e) null else e }, Modifier.fillMaxWidth(), wide = true) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val (label, color) = when (e.kind) {
                        LogKind.Retried -> R.string.log_retried to Palette.Good
                        LogKind.Failed -> R.string.log_failed to Palette.Accent
                        LogKind.Stall -> R.string.log_stall to Palette.Muted
                        LogKind.Crash -> R.string.log_crash to Palette.Accent
                    }
                    Text(time.format(java.util.Date(e.time)), fontSize = Type.Caption, color = Palette.Muted)
                    Spacer(Modifier.width(12.dp))
                    Tag(stringResource(label), color)
                    if (e.kind != LogKind.Crash) {
                        Spacer(Modifier.width(12.dp))
                        Text(formatTime(e.positionMs), fontSize = Type.Caption, color = Palette.Muted)
                    }
                }
                if (e.film.isNotEmpty()) Text(e.film, fontSize = Type.Caption, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.summary, fontSize = Type.Caption, color = Palette.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (open == e) e.details.forEach {
                    Text(it, fontSize = 11.sp, color = Palette.Muted, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
                }
            }
        }
    }
    if (entries.isNotEmpty()) TvButton(stringResource(R.string.log_clear), { log.clear(); entries = emptyList() })
}

@Composable
private fun AboutSection(update: UpdateState?, onUpdate: () -> Unit, onCheckUpdates: suspend () -> Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var upToDate by remember { mutableStateOf(false) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    SectionHeader("Torrento Drive", stringResource(R.string.about_version, version))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (update != null) {
            val label = when {
                update.busy -> stringResource(R.string.update_downloading)
                update.failed -> stringResource(R.string.update_failed)
                else -> stringResource(R.string.update_available, update.update.version)
            }
            TvButton(label, onUpdate, primary = true, icon = Icon.Download)
        } else {
            TvButton(stringResource(R.string.about_check_updates), { scope.launch { upToDate = !onCheckUpdates() } })
            if (upToDate) {
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.about_up_to_date), fontSize = Type.Caption, color = Palette.Good)
            }
        }
    }
    if (Metrics.available) {
        val on = Metrics.allowed.value
        Row(
            Modifier.fillMaxWidth().background(Palette.Surface, Radius.M).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(on) { Metrics.choose(!on) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.metrics_title), fontSize = Type.Body, fontWeight = FontWeight.SemiBold, color = if (on) Palette.Text else Palette.Muted)
                Text(stringResource(R.string.metrics_what), fontSize = Type.Caption, color = Palette.Muted, lineHeight = Type.CaptionLine)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.about_source, "github.com/nindzyago/torrento-drive"), fontSize = Type.Caption, color = Palette.Muted)
    Text(stringResource(R.string.about_license), fontSize = Type.Caption, color = Palette.Muted)
}
