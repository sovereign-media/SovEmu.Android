package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import media.sovereign.sovemu.Load
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameFilters
import media.sovereign.sovemu.core.GameIndex
import media.sovereign.sovemu.core.GamePatch
import media.sovereign.sovemu.core.GameSort
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.jumpStops
import media.sovereign.sovemu.core.jumpTo
import media.sovereign.sovemu.core.letterOf

/**
 * One system's games, as the web client's system page: a header with a capsule of chips (Sort,
 * Filters, Jump), a grid of covers, and a side panel with the chosen game's details. With the
 * panel open the D-pad stays in it (nothing behind it can take the focus); B closes it into the
 * grid, on its game. Start opens the filters.
 *
 * Opened on a game from another screen ([openFirst]: Home, Search), the grid scrolls to it and
 * its panel opens; closing the panel lands on its card in the grid, as from any other game.
 */
@Composable
fun SystemScreen(
    panel: GamePanelData,
    system: SystemSummary,
    index: Load<GameIndex>,
    openFirst: Int?,
    sort: GameSort,
    onSort: (GameSort) -> Unit,
    onPlay: (Game, Start) -> Unit,
    onFavourite: suspend (Game, Boolean) -> String?,
    onPatch: suspend (Game, GamePatch?) -> String?,
    modifier: Modifier = Modifier,
) {
    val colour = system.colour()
    // The page's tint: the system's colour from the top-left corner, as on the web. It is the
    // page's only full-screen fill (NavFrame skips its own), and it reaches under the dock.
    val tint = remember(colour) {
        Brush.radialGradient(
            listOf(lerp(Sov.Surface, colour, 0.25f), Sov.Surface),
            center = Offset.Zero,
            radius = 1800f,
        )
    }
    val dock = 64.dp
    Box(
        modifier.fillMaxSize().drawBehind {
            translate(left = -dock.toPx()) {
                drawRect(tint, size = size.copy(width = size.width + dock.toPx()))
            }
        },
    ) {
        when (index) {
            Load.Loading -> Header(
                system, null, null, sort, onSort, 0, {}, null,
                LocalBrandLine.current?.let {
                    Modifier.padding(horizontal = 32.dp).onBrandLine(it, leading = 32.dp)
                } ?: Modifier.padding(32.dp).statusBarsPadding(),
            )

            is Load.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(index.message, color = Sov.Red300)
            }

            is Load.Ready -> Games(
                panel, system, index.value, openFirst, sort, onSort, onPlay, onFavourite, onPatch,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Games(
    panel: GamePanelData,
    system: SystemSummary,
    index: GameIndex,
    openFirst: Int?,
    sort: GameSort,
    onSort: (GameSort) -> Unit,
    onPlay: (Game, Start) -> Unit,
    onFavourite: suspend (Game, Boolean) -> String?,
    onPatch: suspend (Game, GamePatch?) -> String?,
) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var filters by rememberSaveable(stateSaver = FiltersSaver) { mutableStateOf(GameFilters()) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf(openFirst) }
    var jump by remember { mutableStateOf<Int?>(null) }
    val memory = rememberFocusMemory()
    val grid = rememberLazyGridState()
    val brandLine = LocalBrandLine.current
    // Back from a game with the panel open: the panel takes the focus, not the card behind it.
    remember { if (openId != null) memory.pending = null }

    // Every visible card reads this list, so it changes only when the inputs do. The index is
    // in title order already: filtering and re-sorting 1,000 games is well under a frame.
    val shown = remember(index, query, filters, sort) { index.query(query, filters, sort) }
    val stops = remember(shown) { jumpStops(shown) }
    val open = remember(openId, index) {
        openId?.let { id -> index.games.firstOrNull { it.id == id } }
    }

    // Opened on a game (from Home's Recently added): scroll to it and focus it.
    LaunchedEffect(Unit) {
        if (openFirst != null && memory.fresh) {
            val i = shown.indexOfFirst { it.id == openFirst }
            if (i >= 0) {
                grid.scrollToItem(i + 1)
                memory.focus("game:$openFirst")
            }
        }
    }

    /**
     * An overlay closed: the focus goes back to the card it came from (it went with the
     * overlay).
     */
    fun refocus() {
        val key = memory.last ?: return
        scope.launch {
            withFrameNanos { }
            memory.focus(key)
        }
    }
    fun focusGame(i: Int) {
        val g = shown.getOrNull(i) ?: return
        scope.launch {
            if (grid.layoutInfo.visibleItemsInfo.none { it.key == g.id }) grid.scrollToItem(i + 1)
            withFrameNanos { }
            memory.focus("game:${g.id}")
        }
    }

    fun closePanel() {
        val id = openId ?: return
        openId = null
        scope.launch {
            withFrameNanos { }
            memory.focus("game:$id")
        }
    }

    BackHandler(enabled = openId != null, onBack = ::closePanel)

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.ButtonStart, Key.Menu -> {
                    if (openId == null) filtersOpen = true
                    true
                }

                else -> false
            }
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(152.dp),
            state = grid,
            // L1 and R1 move a page of games (none while the game panel is open over the grid).
            modifier = Modifier.fillMaxSize().shoulderPaging(
                grid,
                current = { focusedGame(memory, shown) },
                count = { shown.size },
                focus = ::focusGame,
                enabled = { openId == null },
            ),
            contentPadding = PaddingValues(
                start = 32.dp,
                end = 32.dp,
                bottom = 112.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Header(
                    system, shown.size, index.games.size, sort, onSort,
                    filters.count + if (query.isNotBlank()) 1 else 0,
                    { filtersOpen = true },
                    if (shown.size > 12 && stops.size > 1) {
                        {
                            jump = stops.indexOf(
                                shown.getOrNull(grid.firstVisibleItemIndex)?.title?.let(::letterOf),
                            ).coerceAtLeast(0)
                        }
                    } else {
                        null
                    },
                    // Beside the wordmark where there is one, on its line.
                    brandLine?.let {
                        Modifier.onBrandLine(it, leading = 32.dp).padding(bottom = 8.dp)
                    }
                        ?: Modifier.statusBarsPadding().padding(top = 40.dp, bottom = 8.dp),
                    canJump = sort == GameSort.TITLE,
                )
            }
            if (shown.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        if (index.games.isEmpty()) {
                            "No games for this system yet."
                        } else {
                            "No games match. Try fewer words, or clear the filters."
                        },
                        color = Sov.Slate400,
                        modifier = Modifier
                            .padding(vertical = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(
                                1.dp,
                                Color.White.copy(alpha = 0.15f),
                                RoundedCornerShape(12.dp),
                            )
                            .padding(vertical = 80.dp, horizontal = 32.dp),
                    )
                }
            }
            itemsIndexed(shown, key = { _, g -> g.id }, contentType = { _, _ -> "game" }) { i, g ->
                CoverCard(
                    g,
                    system,
                    memory,
                    isOpen = g.id == openId,
                    initial = i == 0,
                ) { openId = g.id }
            }
        }

        // The panel, its saves and patches, and the collections drawer it opens: Home's too.
        GamePanelHost(open, system, panel, ::closePanel, onPlay, onFavourite, onPatch)
        if (filtersOpen) {
            FilterDrawer(
                index,
                query,
                { query = it },
                filters,
                { filters = it },
                onClose = {
                    filtersOpen = false
                    refocus()
                },
                search = {
                    // A box the D-pad passes over until A swaps in the field (a focused text
                    // field opens a TV's keyboard at once, and the keyboard keeps the D-pad).
                    var typing by remember { mutableStateOf(false) }
                    TvTextField(
                        "Search titles, makers, genres",
                        query,
                        { query = it },
                        typing,
                        { typing = it },
                        action = ImeAction.Search,
                        onAction = { typing = false },
                    )
                },
            )
        }
        jump?.let { at ->
            JumpStrip(
                stops,
                at,
                onIndex = { i ->
                    jump = i
                    scope.launch {
                        delay(FOLLOW_DELAY_MS)
                        if (jump == i) grid.scrollToItem(jumpTo(shown, stops[i]) + 1)
                    }
                },
                onCommit = {
                    jump = null
                    focusGame(jumpTo(shown, stops[at]))
                },
                onCancel = {
                    jump = null
                    refocus()
                },
            )
        }
    }
}

/** The system, its count and the chips beside it. */
@Composable
private fun Header(
    system: SystemSummary,
    shown: Int?,
    total: Int?,
    sort: GameSort,
    onSort: (GameSort) -> Unit,
    filterCount: Int,
    onFilters: () -> Unit,
    onJump: (() -> Unit)?,
    modifier: Modifier,
    canJump: Boolean = true,
) {
    val title = @Composable {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                system.name,
                color = Color.White,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (system.biosMissing) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Sov.Amber500.copy(alpha = 0.2f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LucideIcon(Lucide.Microchip, tint = Sov.Amber200, size = 14.dp)
                    Text(
                        "BIOS missing: games will not start",
                        color = Sov.Amber200,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
    val chips = @Composable {
        if (total != null) {
            // The count sits with the controls that change it.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    if (shown == total) "$total games" else "$shown of $total",
                    color = Sov.Slate400,
                    fontSize = 14.sp,
                )
                ChipStrip {
                    SortChip(sort, onSort)
                    ChipDivider()
                    Chip(
                        if (filterCount > 0) "Filters ($filterCount)" else "Filters",
                        Lucide.SlidersHorizontal,
                        onFilters,
                        on = filterCount > 0,
                    )
                    // Kept in place outside title order, dimmed, so the strip does not redraw
                    // without it: letters only mean something in title order.
                    if (onJump != null) Chip("Jump", Lucide.BookA, onJump, enabled = canJump)
                }
            }
        }
    }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // The name in the middle of the space between the wordmark and the controls.
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { title() }
        chips()
    }
}
