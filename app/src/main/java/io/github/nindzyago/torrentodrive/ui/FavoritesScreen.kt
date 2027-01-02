package io.github.nindzyago.torrentodrive.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.CatalogKind
import io.github.nindzyago.torrentodrive.Favorite
import io.github.nindzyago.torrentodrive.Favorites
import io.github.nindzyago.torrentodrive.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where one is in favourites: the open list or kind (neither: all), the card to put focus on, and how the cards were scrolled when it was opened. */
internal data class FavoritesPlace(val list: String? = null, val key: String? = null, val kind: CatalogKind? = null, val scroll: ScrollSpot? = null) {
    /** How to scroll [keys] at the start: as it was, if the card is still on the screen then, else from the card's row. */
    fun start(keys: List<String>): ScrollSpot {
        val at = keys.indexOf(key).coerceAtLeast(0)
        return scroll?.takeIf { at in it.index until it.index + SEEN } ?: ScrollSpot(at)
    }

    private companion object {
        /** Cards that are surely on the screen after the first visible one: two rows. */
        const val SEEN = 12
    }
}

/** What is open over the screen: a film's menu, a list's menu, or naming a list. */
internal sealed interface FavoritesDialog {
    data class Film(val key: String) : FavoritesDialog
    data class ListMenu(val name: String) : FavoritesDialog
    /** [film]: goes into the new list at once. */
    data class NewList(val film: String? = null) : FavoritesDialog
    data class Rename(val name: String) : FavoritesDialog
}

/** Favourites: all of them, films and series apart if there are both, and the user's lists if there are any. OK opens a film, OK held opens its menu. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FavoritesScreen(
    favorites: Favorites,
    place: FavoritesPlace,
    onPlace: (FavoritesPlace) -> Unit,
    onDialog: (FavoritesDialog) -> Unit,
    onOpen: (Favorite) -> Unit,
    onBack: () -> Unit,
) {
    val data = favorites.data
    val scope = rememberCoroutineScope()
    val list = place.list?.takeIf { it in data.lists }
    val kinds = data.kinds
    val kind = place.kind?.takeIf { list == null && it in kinds }
    val shown = if (kind != null) data.ofKind(kind) else data.inList(list)
    val allChip = remember { FocusRequester() }
    val chips = remember(data.lists) { data.lists.associateWith { FocusRequester() } }
    val kindChips = remember { CatalogKind.entries.associateWith { FocusRequester() } }
    val newList = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    val selectedChip = if (data.lists.isEmpty() && kinds.isEmpty()) newList else kindChips[kind] ?: chips[list] ?: allChip
    // the card in focus and where it stood: when it leaves the list, its neighbour takes over
    var focusedAt by remember { mutableStateOf(0) }
    val wanted = shown.firstOrNull { it.key == place.key } ?: shown.getOrNull(focusedAt.coerceAtMost(shown.lastIndex.coerceAtLeast(0)))
    val start = remember { place.start(shown.map { it.key }) }
    val grid = rememberLazyGridState(start.index, start.offset)

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(R.string.favorites), Type.Headline)
            Spacer(Modifier.width(20.dp))
            if (data.films.isNotEmpty() || data.lists.isNotEmpty()) {
                Row(
                    Modifier.focusProperties { enter = { selectedChip } }.focusGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGap),
                ) {
                    if (data.lists.isNotEmpty() || kinds.isNotEmpty()) {
                        TvButton(stringResource(R.string.all_count, data.films.size), { onPlace(FavoritesPlace()) }, Modifier.focusRequester(allChip), selected = list == null && kind == null)
                    }
                    kinds.forEach { k ->
                        TvButton("${stringResource(k.title)} · ${data.ofKind(k).size}", { onPlace(FavoritesPlace(kind = k)) }, Modifier.focusRequester(kindChips.getValue(k)), selected = kind == k)
                    }
                    data.lists.forEach { name ->
                        TvButton(
                            "$name · ${data.inList(name).size}", { onPlace(FavoritesPlace(name)) }, Modifier.focusRequester(chips.getValue(name)),
                            selected = list == name, onLongClick = { onDialog(FavoritesDialog.ListMenu(name)) },
                        )
                    }
                    TvButton(stringResource(R.string.list_add), { onDialog(FavoritesDialog.NewList()) }, Modifier.focusRequester(newList), icon = Icon.Plus)
                }
            }
        }
        val hint = when {
            data.films.isEmpty() -> R.string.favorites_empty
            shown.isEmpty() -> R.string.list_empty
            list != null -> R.string.list_hint
            else -> R.string.favorites_hint
        }
        Text(stringResource(hint), fontSize = Type.Caption, color = Palette.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        if (shown.isEmpty()) {
            LaunchedEffect(data.lists, list) { (if (data.films.isEmpty() && data.lists.isEmpty()) back else selectedChip).focusSoon() }
            if (data.films.isEmpty() && data.lists.isEmpty()) TvButton(stringResource(R.string.player_back), onBack, Modifier.focusRequester(back), primary = true, large = true)
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Fixed(6),
            (if (Style.windows) Modifier.fillMaxSize().window(out = 8.dp) else Modifier.bleed(0.dp, ScreenInset)).focusProperties { exit = { if (it == FocusDirection.Up) selectedChip else FocusRequester.Default } }.focusGroup(),
            state = grid,
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 6.dp, bottom = ScreenInset),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(shown, key = { _, f -> f.key }) { i, film ->
                val focus = remember { FocusRequester() }
                // on opening, after a film left, after another list was picked
                if (film.key == wanted?.key) LaunchedEffect(list, kind, shown.size) { focus.focusSoon() }
                // the title under the poster comes into view with it
                val whole = remember { BringIntoViewRequester() }
                Box(Modifier.bringIntoViewRequester(whole)) {
                    PosterCard(
                        film.item, film.poster, Modifier.focusRequester(focus),
                        onFocus = {
                            focusedAt = i
                            if (place.key != film.key) onPlace(FavoritesPlace(list, film.key, kind))
                            scope.launch { whole.bringIntoView() }
                        },
                        onLongClick = { onDialog(FavoritesDialog.Film(film.key)) },
                    ) {
                        onPlace(FavoritesPlace(list, film.key, kind, ScrollSpot(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)))
                        onOpen(film)
                    }
                }
            }
        }
    }
}

/** Focus for something just put on the screen: at once it would get the focus but not notice it, and stay without its outline. */
private suspend fun FocusRequester.focusSoon() {
    delay(50)
    runCatching { requestFocus() }
}

/** The dialogs of favourites; the film's one opens from the other screens too. */
@Composable
internal fun FavoritesDialogs(dialog: FavoritesDialog, favorites: Favorites, onDialog: (FavoritesDialog?) -> Unit, onList: (String?) -> Unit) {
    val data = favorites.data
    val close = { onDialog(null) }
    when (dialog) {
        is FavoritesDialog.Film -> {
            val film = data.films.firstOrNull { it.key == dialog.key }
            if (film == null) {
                LaunchedEffect(Unit) { close() }
                return
            }
            Menu(shortTitle(film.item.title), stringResource(R.string.film_lists), close) { first ->
                data.lists.forEachIndexed { i, name ->
                    MenuItem(name, if (name in film.lists) Icon.Check else null, if (i == 0) Modifier.focusRequester(first) else Modifier) {
                        favorites.change { it.toggle(film.item, name) }
                    }
                }
                MenuItem(stringResource(R.string.list_new), Icon.Plus, if (data.lists.isEmpty()) Modifier.focusRequester(first) else Modifier) { onDialog(FavoritesDialog.NewList(film.key)) }
                MenuItem(stringResource(R.string.favorites_remove), Icon.HeartOutline) {
                    favorites.change { it.remove(film.item) }
                    close()
                }
            }
        }
        is FavoritesDialog.ListMenu -> Menu(dialog.name, null, close) { first ->
            MenuItem(stringResource(R.string.list_rename), null, Modifier.focusRequester(first)) { onDialog(FavoritesDialog.Rename(dialog.name)) }
            MenuItem(stringResource(R.string.list_delete), null, hint = stringResource(R.string.list_delete_hint)) {
                favorites.change { it.deleteList(dialog.name) }
                onList(null)
                close()
            }
        }
        is FavoritesDialog.NewList -> ListName(
            stringResource(R.string.list_new), "",
            listOf(R.string.list_kids, R.string.list_later, R.string.list_together).map { stringResource(it) }.filter { data.listNamed(it) == null }, close,
        ) { name ->
            favorites.change { it.addList(name) }
            val list = favorites.data.listNamed(name)
            val film = favorites.data.films.firstOrNull { it.key == dialog.film }
            if (list != null && film != null && list !in film.lists) favorites.change { it.toggle(film.item, list) }
            if (film == null) onList(list)
            close()
        }
        is FavoritesDialog.Rename -> ListName(stringResource(R.string.list_rename), dialog.name, emptyList(), close) { name ->
            favorites.change { it.renameList(dialog.name, name) }
            favorites.data.listNamed(name)?.let(onList)
            close()
        }
    }
}

/** A column of choices in the middle of the screen; focus starts on the one given the requester. */
@Composable
private fun Menu(title: String, subtitle: String?, onClose: () -> Unit, content: @Composable ColumnScope.(FocusRequester) -> Unit) {
    val first = remember { FocusRequester() }
    // a menu opened by holding OK gets the release of that press, and it must not pick anything
    var armed by remember { mutableStateOf(false) }
    Dialog(onClose) {
        LaunchedEffect(Unit) { first.focusSoon() }
        Column(
            Modifier
                .width(400.dp)
                .heightIn(max = 460.dp)
                .background(Palette.Bg, Radius.L)
                .border(1.dp, Palette.Line, Radius.L)
                .onPreviewKeyEvent { e ->
                    if (e.key !in OkKeys) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) armed = true
                    !armed
                }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Heading(title, Type.Title, maxLines = 2)
            if (subtitle != null) Text(subtitle, fontSize = Type.Caption, color = Palette.Muted)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content(first) }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: Icon?, modifier: Modifier = Modifier, hint: String? = null, onClick: () -> Unit) {
    TvCard(onClick, modifier.fillMaxWidth(), wide = true) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp)) { if (icon != null) TvIcon(icon, if (icon == Icon.Check) Palette.Accent else Palette.Text, 18.dp) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(text, fontSize = Type.Body, fontWeight = FontWeight.Medium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hint != null) Text(hint, fontSize = Type.Caption, color = Palette.Muted, lineHeight = Type.CaptionLine)
            }
        }
    }
}

/** Naming a list: ready names to pick with one press, or the app's keyboard. */
@Composable
private fun ListName(title: String, initial: String, ready: List<String>, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val first = remember { FocusRequester() }
    var openKeyboard by remember { mutableStateOf(if (ready.isEmpty()) 1 else 0) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { if (ready.isNotEmpty()) first.focusSoon() }
        Column(Modifier.fillMaxSize().background(Palette.Bg).padding(horizontal = ScreenGutter, vertical = ScreenInset), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Heading(title, Type.Headline)
            if (ready.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGap), modifier = Modifier.padding(horizontal = 6.dp)) {
                    ready.forEachIndexed { i, r -> TvButton(r, { onDone(r) }, if (i == 0) Modifier.focusRequester(first) else Modifier) }
                }
            }
            Box(
                Modifier.width(720.dp).background(Palette.Glass, Radius.Button).border(1.dp, Palette.Line, Radius.Button).padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    name.ifEmpty { stringResource(if (ready.isEmpty()) R.string.list_name else R.string.list_name_own) },
                    fontSize = Type.Body, color = if (name.isEmpty()) Palette.Muted else Palette.Text, maxLines = 1, overflow = TextOverflow.StartEllipsis,
                )
            }
            TvKeyboard(
                name, { name = it.take(MAX_NAME) },
                onSearch = { onDone(name) },
                onClose = onClose,
                onLeaveUp = { if (ready.isNotEmpty()) runCatching { first.requestFocus() } },
                openRequest = openKeyboard,
                startOnSearch = false,
                onBlur = {},
                modifier = Modifier.width(720.dp),
                confirm = stringResource(R.string.list_save),
            )
        }
    }
}

private const val MAX_NAME = 30

/** The mark of a favourite on a card's corner. */
@Composable
internal fun FavoriteMark(modifier: Modifier = Modifier) {
    Box(modifier.padding(8.dp).size(28.dp).background(Palette.Bg.copy(alpha = 0.8f), CircleShape), contentAlignment = Alignment.Center) {
        TvIcon(Icon.Heart, Palette.Accent, 16.dp)
    }
}

/** A short message at the bottom of the screen: added to favourites, removed. */
@Composable
internal fun Notice(text: String, added: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(bottom = 24.dp).background(Palette.SurfaceHi, Radius.Note).border(1.dp, Palette.Line, Radius.Note).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TvIcon(if (added) Icon.Heart else Icon.HeartOutline, Palette.Accent, 18.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = Type.Body, color = Palette.Text)
    }
}
