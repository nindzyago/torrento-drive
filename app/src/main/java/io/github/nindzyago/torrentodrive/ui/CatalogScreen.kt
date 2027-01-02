package io.github.nindzyago.torrentodrive.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.tv.material3.Text
import io.github.nindzyago.torrentodrive.CatalogKind
import io.github.nindzyago.torrentodrive.Genre
import io.github.nindzyago.torrentodrive.R
import io.github.nindzyago.torrentodrive.trackers.Browse
import io.github.nindzyago.torrentodrive.trackers.TorrentItem
import kotlinx.coroutines.launch

/** How far a list is scrolled: its first visible item and how much of that item is already past the edge. */
internal data class ScrollSpot(val index: Int = 0, val offset: Int = 0)

/**
 * Where to put focus when coming back to the catalogue from a release opened there, and how everything was scrolled then:
 * a card put anywhere else would slide to its place before the user's eyes as soon as it gets the focus.
 */
internal data class CatalogReturn(
    val kind: CatalogKind,
    val browse: Browse,
    val itemKey: String,
    /** The card's place in its row when it was opened. */
    val itemIndex: Int,
    val page: ScrollSpot,
    val rows: Map<Browse, ScrollSpot>,
) {
    /** How to scroll the row of [browse], now made of [keys]. If the opened card has moved in its row, the row moves along with it. */
    fun rowSpot(browse: Browse, keys: List<String>): ScrollSpot {
        val spot = rows[browse] ?: ScrollSpot()
        if (browse != this.browse) return spot
        val now = keys.indexOf(itemKey)
        if (now < 0) return spot
        val index = spot.index + now - itemIndex
        return if (index < 0) ScrollSpot() else spot.copy(index = index)
    }
}

/** What the catalogue's screens show. */
internal class CatalogView(
    val row: (CatalogKind, Browse, Genre?) -> List<TorrentItem>,
    /** The genres a screen can be narrowed to, and the one chosen on each. */
    val genres: (CatalogKind) -> List<Genre>,
    val picked: SnapshotStateMap<CatalogKind, Genre>,
    val loading: Boolean,
    /** Above the rows: sign-in needed, refresh failed. */
    val notes: List<String>,
    val poster: (TorrentItem) -> String?,
    val askPoster: (TorrentItem) -> Unit,
    val isFavorite: (TorrentItem) -> Boolean,
    /** OK held on a card. */
    val onFavorite: (TorrentItem) -> Unit,
)

private val PosterSize = DpSize(136.dp, 204.dp)

/** Between a window's frame and the posters in it. */
private val WindowInset = 14.dp

/** The height of the screen's title above the first row. */
private val TitleRoom = 60.dp

/**
 * The names of the screens, at the top of all of them. Focusing a name is enough to go there; Down or OK goes into the screen.
 * Focus coming from below or from the side lands on the open screen's name, so that it never turns the page by accident.
 * [selectedNow] is asked at that very moment: Back changes the screen and moves focus here before anything is redrawn.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ScreenTabs(names: List<String>, selectedNow: () -> Int, focus: List<FocusRequester>, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val focusManager = LocalFocusManager.current
    val selected = selectedNow()
    Row(
        modifier
            .focusProperties { enter = { focus.getOrNull(selectedNow()) ?: FocusRequester.Default } }
            .focusGroup()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        names.forEachIndexed { i, name ->
            var focused by remember { mutableStateOf(false) }
            Text(
                if (Style.windows) "${i + 1} $name" else name,
                fontSize = Type.Caption,
                fontWeight = FontWeight.SemiBold,
                color = if (focused) Palette.OnAccent else if (i != selected) Palette.Muted else if (Style.windows) Palette.Text else Palette.Bg,
                maxLines = 1,
                modifier = Modifier
                    .focusRequester(focus[i])
                    .focusProperties { if (i == 0) left = FocusRequester.Cancel }
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onSelect(i)
                    }
                    .focusGlow(focused, Radius.Button)
                    .clip(Radius.Button)
                    .background(if (focused) Palette.Accent else if (i == selected && !Style.windows) Palette.Text else Color.Transparent)
                    .drawBehind {
                        // a numbered workspace, the open one underlined
                        val line = 2.dp.toPx()
                        if (Style.windows && i == selected) drawRect(Palette.Accent, Offset(0f, size.height - line), Size(size.width, line))
                    }
                    .clickable { focusManager.moveFocus(FocusDirection.Down) }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }
    }
}

/** One screen of the catalogue: its name with the genres to narrow it to, a row of popular releases and a row of new ones. */
@Composable
internal fun CatalogPage(
    kind: CatalogKind,
    view: CatalogView,
    restore: CatalogReturn?,
    onRestored: () -> Unit,
    onOpen: (TorrentItem, CatalogReturn) -> Unit,
) {
    val genres by remember(view, kind) { derivedStateOf { view.genres(kind) } }
    val genre = view.picked[kind]?.takeIf { it in genres }
    val rows by remember(view, kind, genre) {
        derivedStateOf { listOf(Browse.Popular, Browse.New).map { it to view.row(kind, it, genre) }.filter { it.second.isNotEmpty() } }
    }
    val column = remember { listState(restore?.page) }
    // another genre's rows start from their beginning
    val rowStates = remember(genre) {
        Browse.entries.associateWith { b -> listState(restore?.rowSpot(b, rows.firstOrNull { it.first == b }?.second.orEmpty().map(::itemKey))) }
    }
    val scope = rememberCoroutineScope()
    LazyColumn(state = column, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)) {
        item(key = "title") {
            Column(Modifier.padding(horizontal = ScreenGutter)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Heading(stringResource(kind.title), Type.Display)
                    if (genres.isNotEmpty()) GenreChips(genres, genre) { if (it == null) view.picked.remove(kind) else view.picked[kind] = it }
                }
                view.notes.forEach { Text(it, fontSize = Type.Caption, color = Palette.Warn) }
                if (rows.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(if (view.loading) R.string.shelves_loading else R.string.shelves_empty), fontSize = Type.Caption, color = Palette.Muted)
                }
            }
        }
        itemsIndexed(rows, key = { _, r -> r.first to genre }) { i, (browse, items) ->
            // the row in focus is in view whole, with its name and the films' titles; with the first one the screen's title comes back too
            val whole = remember { BringIntoViewRequester() }
            var size by remember { mutableStateOf(Size.Zero) }
            val above = with(LocalDensity.current) { if (i == 0) TitleRoom.toPx() else 0f }
            val name = stringResource(if (browse == Browse.Popular) R.string.shelf_popular else R.string.shelf_new)
            Column(
                Modifier.bringIntoViewRequester(whole).onSizeChanged { size = it.toSize() }.padding(top = if (Style.windows) 24.dp else 12.dp).onFocusChanged {
                    if (it.hasFocus) scope.launch { whole.bringIntoView(Rect(0f, -above, size.width, size.height)) }
                }.then(if (Style.windows) Modifier.padding(horizontal = ScreenGutter - WindowInset).window(name, 0.dp).padding(start = 2.dp, top = 10.dp, end = 2.dp, bottom = 8.dp) else Modifier),
            ) {
                // a window has its name on the frame
                if (!Style.windows) Text(
                    name,
                    fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = Palette.Muted,
                    modifier = Modifier.padding(horizontal = ScreenGutter),
                )
                PosterRow(items, view, rowStates.getValue(browse), i == 0, restore?.takeIf { it.browse == browse }?.itemKey, onRestored) { n, item ->
                    onOpen(item, CatalogReturn(kind, browse, itemKey(item), n, column.spot(), rowStates.mapValues { it.value.spot() }))
                }
            }
        }
    }
}

private fun listState(spot: ScrollSpot?) = LazyListState(spot?.index ?: 0, spot?.offset ?: 0)

private fun LazyListState.spot() = ScrollSpot(firstVisibleItemIndex, firstVisibleItemScrollOffset)

/** "All" and the genres; focus comes to the chosen one. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GenreChips(genres: List<Genre>, picked: Genre?, onPick: (Genre?) -> Unit) {
    val focus = remember { (listOf<Genre?>(null) + Genre.entries).associateWith { FocusRequester() } }
    Row(
        Modifier.padding(start = 14.dp).focusProperties { enter = { focus.getValue(picked) } }.focusGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGap),
    ) {
        (listOf<Genre?>(null) + genres).forEach { g ->
            key(g) { TvButton(stringResource(g?.title ?: R.string.genre_all), { onPick(g) }, Modifier.focusRequester(focus.getValue(g)), selected = g == picked) }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
private fun PosterRow(
    items: List<TorrentItem>,
    view: CatalogView,
    row: LazyListState,
    firstRow: Boolean,
    restoreKey: String?,
    onRestored: () -> Unit,
    onOpen: (Int, TorrentItem) -> Unit,
) {
    val first = remember { FocusRequester() }
    LazyRow(
        state = row,
        // Up and Down come back to the card left in this row; the first time, Down from the screen's name takes its first card
        modifier = if (firstRow && row.firstVisibleItemIndex == 0) Modifier.focusRestorer(first) else Modifier.focusRestorer(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = if (Style.windows) WindowInset - 2.dp else ScreenGutter, vertical = 8.dp),
    ) {
        itemsIndexed(items, key = { _, it -> itemKey(it) }) { n, item ->
            // a poster found for one card must not redraw all the others
            val poster by remember(view, item) { derivedStateOf { view.poster(item) } }
            val favorite by remember(view, item) { derivedStateOf { view.isFavorite(item) } }
            val focus = remember { FocusRequester() }
            if (itemKey(item) == restoreKey) {
                LaunchedEffect(Unit) { if (runCatching { focus.requestFocus() }.isSuccess) onRestored() }
            }
            PosterCard(
                item, poster, Modifier.focusRequester(focus).then(if (n == 0) Modifier.focusRequester(first) else Modifier),
                favorite = favorite, onAsk = { view.askPoster(item) }, onLongClick = { view.onFavorite(item) },
            ) { onOpen(n, item) }
        }
    }
}

/** A film as its poster with the title below; [favorite] puts a heart on the corner. */
@Composable
internal fun PosterCard(
    item: TorrentItem,
    poster: String?,
    modifier: Modifier,
    favorite: Boolean = false,
    onAsk: () -> Unit = {},
    onFocus: () -> Unit = {},
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    LaunchedEffect(item.link) { onAsk() }
    val title = shortTitle(item.title)
    Column(Modifier.width(PosterSize.width)) {
        TvCard(onClick, modifier.onFocusChanged { if (it.isFocused) onFocus() }, onLongClick) {
            Box {
                PosterImage(poster, title, 48.sp, Modifier.width(PosterSize.width).height(PosterSize.height), card = PosterSize)
                if (favorite) FavoriteMark(Modifier.align(Alignment.TopEnd))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = Type.Caption, fontWeight = FontWeight.Medium, color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
