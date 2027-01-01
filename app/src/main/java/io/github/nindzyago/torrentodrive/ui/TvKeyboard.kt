package io.github.nindzyago.torrentodrive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.R
import java.util.Locale

/** OK on the remote, and the confirm button of a gamepad (A, or ✕ on a PlayStation pad). */
internal val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.ButtonA)
private val BackKeys = setOf(Key.Back, Key.ButtonB, Key.Escape)

/** Keyboard layouts: the Cyrillic and Latin letters (lower case: a search doesn't need capitals). */
enum class KeyboardLayout(val rows: List<String>) {
    Ru(listOf("йцукенгшщзхъ", "фывапролджэё", "ячсмитьбю")),
    En(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"));

    companion object {
        /** The layout to open with: the one the text is written in, otherwise the box's language. */
        fun guess(text: String): KeyboardLayout {
            val last = text.lastOrNull { it.isLetter() }
            return when {
                last != null && last in 'a'..'z' || last != null && last in 'A'..'Z' -> En
                last != null -> Ru
                Locale.getDefault().language == "ru" -> Ru
                else -> En
            }
        }
    }
}

/** What a key does. */
private sealed interface KeyAction {
    data class Char(val c: kotlin.Char) : KeyAction
    data object Space : KeyAction
    data object Delete : KeyAction
    data object Clear : KeyAction
    data object Layout : KeyAction
    data object Search : KeyAction
}

/** A key of the on-screen keyboard: what it does and how wide it is (a letter key is 1). */
private class KbKey(val action: KeyAction, val weight: Float = 1f)

private fun rowsOf(layout: KeyboardLayout): List<List<KbKey>> =
    listOf("1234567890".map { KbKey(KeyAction.Char(it)) }) +
        layout.rows.map { row -> row.map { KbKey(KeyAction.Char(it)) } } +
        listOf(
            listOf(
                KbKey(KeyAction.Layout, 1.6f),
                KbKey(KeyAction.Space, 4f),
                KbKey(KeyAction.Delete, 1.6f),
                KbKey(KeyAction.Clear, 1.8f),
                KbKey(KeyAction.Search, 2.6f),
            ),
        )

/** Where a key's middle falls across its row, from 0 to 1: Up and Down go to the nearest key in the next row. */
private fun centerOf(row: List<KbKey>, index: Int): Float {
    val total = row.sumOf { it.weight.toDouble() }.toFloat()
    val before = row.take(index).sumOf { it.weight.toDouble() }.toFloat()
    return (before + row[index].weight / 2f) / total
}

/** Position of the highlighted key. */
private data class KbCursor(val row: Int, val col: Int)

private fun searchKey(rows: List<List<KbKey>>) = KbCursor(rows.lastIndex, rows.last().indexOfFirst { it.action == KeyAction.Search })

/**
 * The search field of the home screen. It is never typed into directly: OK on it opens [TvKeyboard]
 * (the app's own on-screen keyboard, not the box's system one), which edits [value].
 * [focused] draws the accent outline; [editing] shows the cursor while the keyboard is open.
 */
@Composable
fun SearchField(
    value: String,
    placeholder: String,
    editing: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var okDown by remember { mutableStateOf(false) }
    Box(
        modifier
            .onFocusChanged { focused = it.hasFocus }
            .onKeyEvent { e ->
                if (e.key !in OkKeys) return@onKeyEvent false
                // open on release, so the press that brought focus here doesn't count
                if (e.type == KeyEventType.KeyDown) okDown = true
                if (e.type == KeyEventType.KeyUp && okDown) {
                    okDown = false
                    onOpen()
                }
                true
            }
            .focusable()
            .background(Palette.Glass, RoundedCornerShape(50))
            .border(
                if (focused || editing) 2.dp else 1.dp,
                if (focused || editing) Accent else Palette.Line,
                RoundedCornerShape(50),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvIcon(Icon.Search, Muted, 15.dp)
            Spacer(Modifier.width(8.dp))
            if (value.isEmpty() && !editing) {
                Text(placeholder, color = Muted, fontSize = Type.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(value, color = Palette.Text, fontSize = Type.Caption, maxLines = 1, overflow = TextOverflow.StartEllipsis, modifier = Modifier.weight(1f, fill = false))
                if (editing) Box(Modifier.padding(start = 1.dp).width(2.dp).height(16.dp).background(Accent))
            }
        }
    }
}

/**
 * The app's own on-screen keyboard for the search field: digits, letters (Russian or English), and a bottom row
 * with the layout switch, space, delete, clear and **Search**.
 *
 * It is a single focusable element that moves its highlight itself, so the remote can't wander out of it onto
 * whatever lies behind: Up from the top row calls [onLeaveUp], Back calls [onClose].
 * Each new value of [openRequest] takes focus and puts the highlight on Search when [startOnSearch] is set
 * (a recent query picked to be run again or corrected), otherwise on the first letter.
 * Hardware keys also work: letters and digits typed on a remote or a keyboard, Delete, and the gamepad's
 * X (delete) and Y (space).
 */
@Composable
fun TvKeyboard(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClose: () -> Unit,
    onLeaveUp: () -> Unit,
    openRequest: Int,
    startOnSearch: Boolean,
    onBlur: () -> Unit,
    modifier: Modifier = Modifier,
    /** What the last key says when the text isn't for a search. */
    confirm: String? = null,
) {
    val focus = remember { FocusRequester() }
    var layout by remember { mutableStateOf(KeyboardLayout.guess(value)) }
    val rows = rowsOf(layout)
    // a new name is typed first and saved after
    var cursor by remember { mutableStateOf(if (confirm != null) KbCursor(1, 0) else searchKey(rows)) }
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(openRequest) {
        if (openRequest <= 0) return@LaunchedEffect
        layout = KeyboardLayout.guess(value)
        val r = rowsOf(layout)
        cursor = if (startOnSearch && value.isNotBlank()) searchKey(r) else KbCursor(1, 0)
        runCatching { focus.requestFocus() }
    }

    fun press(action: KeyAction) {
        when (action) {
            is KeyAction.Char -> onValueChange(value + action.c)
            KeyAction.Space -> if (value.isNotEmpty() && !value.endsWith(' ')) onValueChange("$value ")
            KeyAction.Delete -> if (value.isNotEmpty()) onValueChange(value.dropLast(1))
            KeyAction.Clear -> {
                onValueChange("")
                // start over: the highlight goes to the letters
                cursor = KbCursor(1, 0)
            }
            KeyAction.Layout -> {
                layout = if (layout == KeyboardLayout.Ru) KeyboardLayout.En else KeyboardLayout.Ru
            }
            KeyAction.Search -> if (value.isNotBlank()) onSearch()
        }
    }

    fun move(dRow: Int, dCol: Int) {
        val row = rows[cursor.row]
        if (dCol != 0) {
            // left and right wrap around the row
            cursor = cursor.copy(col = (cursor.col + dCol + row.size) % row.size)
            return
        }
        val target = cursor.row + dRow
        if (target < 0) {
            onLeaveUp()
            return
        }
        if (target > rows.lastIndex) return
        val x = centerOf(row, cursor.col)
        val next = rows[target]
        val col = next.indices.minBy { kotlin.math.abs(centerOf(next, it) - x) }
        cursor = KbCursor(target, col)
    }

    fun onKey(e: KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        val repeat = e.nativeKeyEvent.repeatCount > 0
        when (e.key) {
            Key.DirectionUp -> { if (down) move(-1, 0); return true }
            Key.DirectionDown -> { if (down) move(1, 0); return true }
            Key.DirectionLeft -> { if (down) move(0, -1); return true }
            Key.DirectionRight -> { if (down) move(0, 1); return true }
            in BackKeys -> { if (e.type == KeyEventType.KeyUp) onClose(); return true }
            Key.Backspace, Key.Delete, Key.ButtonX -> { if (down) press(KeyAction.Delete); return true }
            Key.ButtonY -> { if (down && !repeat) press(KeyAction.Space); return true }
            in OkKeys -> {
                val action = rows[cursor.row][cursor.col].action
                // holding OK repeats only Delete
                if (down && (!repeat || action == KeyAction.Delete)) press(action)
                return true
            }
        }
        // letters and digits from a hardware keyboard or the remote's number keys
        val code = e.utf16CodePoint
        if (down && code > 0 && !Character.isISOControl(code)) {
            val c = code.toChar().lowercaseChar()
            if (c == ' ') press(KeyAction.Space) else if (c.isLetterOrDigit()) press(KeyAction.Char(c))
            return true
        }
        return false
    }

    Column(
        modifier
            .focusRequester(focus)
            .onFocusChanged {
                // focus taken away from outside (not by the keys above): the keyboard closes
                if (focused && !it.isFocused) onBlur()
                focused = it.isFocused
            }
            .onKeyEvent(::onKey)
            .focusable()
            .background(Palette.Bg.copy(alpha = 0.94f), Radius.L)
            .border(1.dp, Palette.Line, Radius.L)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        rows.forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEachIndexed { c, key ->
                    KeyCap(key, layout, confirm, highlighted = focused && cursor == KbCursor(r, c), Modifier.weight(key.weight))
                }
            }
        }
    }
}

@Composable
private fun KeyCap(key: KbKey, layout: KeyboardLayout, confirm: String?, highlighted: Boolean, modifier: Modifier) {
    val search = key.action == KeyAction.Search
    val bg = when {
        highlighted -> Accent
        search -> Palette.AccentDim
        else -> Palette.Glass
    }
    Box(
        modifier
            .height(38.dp)
            .background(bg, Radius.S)
            .border(1.dp, if (highlighted || search) Color.Transparent else Palette.Line, Radius.S),
        contentAlignment = Alignment.Center,
    ) {
        val label = when (val a = key.action) {
            is KeyAction.Char -> a.c.toString()
            KeyAction.Space -> stringResource(R.string.kb_space)
            KeyAction.Delete -> "⌫"
            KeyAction.Clear -> stringResource(R.string.kb_clear)
            // the switch names the layout it switches to
            KeyAction.Layout -> if (layout == KeyboardLayout.Ru) "ABC" else "АБВ"
            KeyAction.Search -> confirm ?: stringResource(R.string.kb_search)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (search && confirm == null) {
                TvIcon(Icon.Search, if (highlighted) Palette.OnAccent else Palette.Text, 15.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label,
                fontSize = if (key.action is KeyAction.Char) Type.Body else Type.Caption,
                fontWeight = if (search || highlighted) FontWeight.SemiBold else FontWeight.Medium,
                color = if (highlighted) Palette.OnAccent else Palette.Text,
                maxLines = 1,
            )
        }
    }
}
