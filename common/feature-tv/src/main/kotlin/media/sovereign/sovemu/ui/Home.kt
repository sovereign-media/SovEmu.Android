package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import media.sovereign.sovemu.Load
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GamePatch
import media.sovereign.sovemu.core.HomeFeed
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.byline
import media.sovereign.sovemu.core.game

private const val ADVANCE_MS = 9000L

/**
 * Home, as the web client's: a hero of featured games over rows of games to continue, systems
 * and recently added games. The D-pad moves between rows and along them; on the hero, left and
 * right change game and A opens its details. Every game card opens the game's panel, here over Home (a system
 * card opens its page). X searches every system.
 */
@Composable
fun HomeScreen(
    feed: Load<HomeFeed>,
    systems: List<SystemSummary>,
    onPlay: (Game, Start) -> Unit,
    onSystem: (SystemSummary, Int?) -> Unit,
    onSearch: () -> Unit,
    server: String,
    onRetry: () -> Unit,
    onSignOut: () -> Unit,
    panel: GamePanelData,
    onFavourite: suspend (Game, Boolean) -> String?,
    onPatch: suspend (Game, GamePatch?) -> String?,
    modifier: Modifier = Modifier,
) {
    when (feed) {
        Load.Loading -> Box(
            modifier.fillMaxWidth().height(HERO_HEIGHT).background(Sov.Panel.copy(alpha = 0.4f)),
        )

        is Load.Failed -> Unreachable(
            server,
            feed.message,
            onRetry,
            onSignOut,
            modifier.padding(start = LocalNavInset.current),
        )

        is Load.Ready -> HomeContent(
            feed.value, systems, onPlay, onSystem, onSearch, panel, onFavourite, onPatch, modifier,
        )
    }
}

@Composable
private fun HomeContent(
    feed: HomeFeed,
    all: List<SystemSummary>,
    onPlay: (Game, Start) -> Unit,
    onSystem: (SystemSummary, Int?) -> Unit,
    onSearch: () -> Unit,
    panel: GamePanelData,
    onFavourite: suspend (Game, Boolean) -> String?,
    onPatch: suspend (Game, GamePatch?) -> String?,
    modifier: Modifier = Modifier,
) {
    val systems = remember(all) { all.filter { it.gameCount > 0 } }
    val byId = remember(all) { all.associateBy { it.id } }
    val memory = rememberFocusMemory()
    val list = rememberLazyListState()
    // How far the page has scrolled past its top, in pixels, while the hero is on it; past the
    // hero, far enough that its backdrop is out of sight. Read where it draws, never in a body.
    val scrolled = {
        if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else OFF_PAGE
    }
    // Back from a game, the game just played is first in Continue playing: the row starts there.
    val recentRow = rememberRecentRowState(feed.recent.firstOrNull()?.id)
    // The featured game showing: the band's copy and its artwork, drawn apart, both follow it.
    var heroIndex by rememberSaveable { mutableIntStateOf(0) }
    // The ticker changes game at once; only the band moving on by itself cross-fades (a fade per
    // D-pad press stacked three or more full-band layers when pressed quickly).
    var heroFades by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    // The game whose details panel is open over Home, and the card the focus goes back to when
    // it closes.
    var detailsId by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailsFrom by rememberSaveable { mutableStateOf("hero:0") }
    val details = remember(detailsId, feed) { detailsId?.let(feed::game) }
    fun openDetails(game: Game, from: String) {
        detailsFrom = from
        detailsId = game.id
    }
    fun closeDetails() {
        if (detailsId == null) return
        detailsId = null
        scope.launch {
            withFrameNanos { }
            memory.focus(detailsFrom)
        }
    }
    BackHandler(enabled = details != null, onBack = ::closeDetails)
    // Back from a game with a panel open: the panel takes the focus, not the card behind it.
    remember { if (detailsId != null) memory.pending = null }
    Box(
        // X (the top face button) searches every system, as on the web.
        modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (details == null && e.type == KeyEventType.KeyDown &&
                (e.key == Key.ButtonY || e.key == Key.Search)
            ) {
                onSearch()
                true
            } else {
                false
            }
        },
    ) {
        // The hero's artwork reaches under the dock, behind the page and moving with it. The page
        // itself starts after the dock: a scrolling page is a focus group, and one that starts
        // under the dock is never a candidate for Right out of it.
        HeroBackdrop(
            feed.featured,
            heroIndex,
            heroFades,
            byId,
            Modifier.offset {
                IntOffset(0, -scrolled())
            },
        )
        LazyColumn(
            Modifier.fillMaxSize().padding(start = LocalNavInset.current),
            state = list,
            contentPadding = PaddingValues(bottom = 112.dp),
        ) {
            item(key = "hero", contentType = "hero") {
                val paused = details != null
                Hero(feed.featured, heroIndex, { i, byPlayer ->
                    heroFades = !byPlayer
                    heroIndex = i
                }, scrolled, byId, memory, systems.isEmpty(), paused, onFocus = {
                    scope.launch {
                        // A frame first: the TV's own scroll, which puts a focused item 30% down
                        // the screen, runs as the focus lands, and this has to come after it.
                        withFrameNanos { }
                        list.animateScrollToItem(0)
                    }
                }, onDetails = { g, from ->
                    // The game's panel, here over Home: details never take the player away.
                    openDetails(g, from)
                })
            }
            // Only the rows on screen are composed and load their art (a Column composed all of
            // them, and again on every Back to Home). The first sits 8dp under the hero, the rest
            // 40dp apart.
            var top = 8.dp
            fun row(key: String, content: @Composable () -> Unit) {
                val gap = top
                item(key = key, contentType = "row") {
                    Box(Modifier.padding(top = gap)) { content() }
                }
                top = 40.dp
            }
            if (feed.recent.isNotEmpty()) {
                row("recent") {
                    HomeRow("Continue playing", Lucide.History, state = recentRow) {
                        itemsIndexed(feed.recent, key = { _, g -> g.id }) { _, g ->
                            GameCard(
                                g,
                                byId[g.system],
                                wide = true,
                                memory = memory,
                                key = "recent:${g.id}",
                            ) {
                                openDetails(g, "recent:${g.id}")
                            }
                        }
                    }
                }
            }
            if (feed.favourites.isNotEmpty()) {
                row("favourites") {
                    HomeRow("Favourites", Lucide.Heart) {
                        itemsIndexed(feed.favourites, key = { _, g -> g.id }) { _, g ->
                            GameCard(
                                g,
                                byId[g.system],
                                wide = false,
                                memory = memory,
                                key = "favourite:${g.id}",
                            ) {
                                openDetails(g, "favourite:${g.id}")
                            }
                        }
                    }
                }
            }
            if (systems.isNotEmpty()) {
                row("systems") {
                    HomeRow("Systems", Lucide.Gamepad2) {
                        itemsIndexed(systems, key = { _, s ->
                            s.id
                        }) { _, s -> SystemCard(s, memory) { onSystem(s, null) } }
                    }
                }
            }
            if (feed.added.isNotEmpty()) {
                row("added") {
                    HomeRow("Recently added", Lucide.Sparkles) {
                        itemsIndexed(feed.added, key = { _, g -> g.id }) { _, g ->
                            GameCard(
                                g,
                                byId[g.system],
                                wide = false,
                                memory = memory,
                                key = "added:${g.id}",
                            ) {
                                openDetails(g, "added:${g.id}")
                            }
                        }
                    }
                }
            }
            if (feed.topRated.isNotEmpty()) {
                row("rated") {
                    HomeRow("Top rated", Lucide.Star) {
                        itemsIndexed(feed.topRated, key = { _, g -> g.id }) { _, g ->
                            GameCard(
                                g,
                                byId[g.system],
                                wide = false,
                                memory = memory,
                                key = "rated:${g.id}",
                            ) {
                                openDetails(g, "rated:${g.id}")
                            }
                        }
                    }
                }
            }
            for (c in feed.collections) {
                if (c.games.isEmpty()) continue
                row("collection:${c.id}") {
                    HomeRow(c.name, Lucide.FolderHeart) {
                        itemsIndexed(c.games, key = { _, g -> g.id }) { _, g ->
                            GameCard(
                                g,
                                byId[g.system],
                                wide = false,
                                memory = memory,
                                key = "collection:${c.id}:${g.id}",
                            ) {
                                openDetails(g, "collection:${c.id}:${g.id}")
                            }
                        }
                    }
                }
            }
        }
        GamePanelHost(
            details,
            details?.let { byId[it.system] },
            panel,
            onClose = ::closeDetails,
            onPlay = onPlay,
            onFavourite = onFavourite,
            onPatch = onPatch,
        )
    }
}

/** The hero's scroll once it has gone off the page: more than any screen is tall. */
private const val OFF_PAGE = 10_000

/** The hero band's height: the first row sits on screen under it (Sovereign's 630 of 1080). */
private val HERO_HEIGHT = 420.dp

/**
 * The hero, after Sovereign's TV hero: featured games one at a time over their artwork, the
 * copy at the top (title, system, byline, description) and no buttons. The band's one control
 * is the ticker at its bottom right, a cell per game: moving along it changes game, A or OK
 * opens the game's details, and the band holds still while it has the focus. The ends are ends:
 * nothing wraps round, left off the first cell goes on to the dock, and moving on by itself
 * stops at the last game.
 */
@Composable
private fun Hero(
    games: List<Game>,
    index: Int,
    /** The game to show, and whether the player chose it (the ticker) or the band moved on. */
    onIndex: (index: Int, byPlayer: Boolean) -> Unit,
    /** The page's scroll, in pixels: the copy fades as it goes up under the wordmark. */
    scrolled: () -> Int,
    systems: Map<String, SystemSummary>,
    memory: FocusMemory,
    empty: Boolean,
    /** A panel is open over the hero: it stays on its game. */
    paused: Boolean,
    onFocus: () -> Unit,
    /** Opens [Game]'s details; the key is the ticker cell the focus goes back to. */
    onDetails: (Game, String) -> Unit,
) {
    val n = games.size
    var focused by remember { mutableStateOf(false) }
    // Scrolled mostly out of sight, the band stops moving on: a change nobody sees still redrew
    // it under the rows every few seconds, and the rows stuttered while being scrolled.
    val bandPx = with(LocalDensity.current) { HERO_HEIGHT.toPx() }
    val hidden by remember { derivedStateOf { scrolled() > bandPx / 2 } }
    LaunchedEffect(index, n, paused, focused, hidden) {
        // Held while the band has the focus, so what OK opens is what the player is looking at.
        if (paused || focused || hidden || index >= n - 1) return@LaunchedEffect
        delay(ADVANCE_MS)
        onIndex(index + 1, false)
    }
    val box = Modifier.fillMaxWidth().height(HERO_HEIGHT)
    if (n == 0) {
        Box(
            box.background(Brush.radialGradient(listOf(Color(0xFF1E2A4A), Sov.Surface))),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(32.dp),
            ) {
                LucideIcon(Lucide.Gamepad2, tint = Sov.Slate500, size = 48.dp)
                Text(
                    if (empty) {
                        "No games yet. Add ROMs to the library (one folder per system: nes/, " +
                            "snes/, …) and rescan."
                    } else {
                        "No artwork yet: fetch game information on the Library page to fill " +
                            "this space."
                    },
                    color = Sov.Slate400,
                )
            }
        }
        return
    }
    val current = index.coerceIn(0, n - 1)
    val game = games[current]
    val system = systems[game.system]
    val cells = remember(n) { List(n) { FocusRequester() } }
    val dock = LocalDockFocus.current
    // The artwork is [HeroBackdrop], behind the page; the band is its copy and its ticker.
    Box(box.onFocusChanged { focused = it.hasFocus }) {
        // Outlined, so every line reads over any picture; faded as the page scrolls, so it is
        // gone before it slides under the wordmark.
        Column(
            Modifier.align(Alignment.TopStart)
                .fadesWithScroll(scrolled)
                .padding(start = 48.dp, top = 64.dp, end = 48.dp)
                .widthIn(max = 800.dp),
        ) {
            OutlinedText(
                game.title,
                Color.White,
                style = TextStyle(fontWeight = FontWeight.Black, fontSize = 44.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                width = 4.dp,
            )
            system?.let {
                OutlinedText(
                    it.name,
                    Color.White,
                    Modifier.padding(top = 4.dp),
                    style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val line = game.byline
            if (line.isNotEmpty()) {
                OutlinedText(
                    line,
                    Sov.Slate300,
                    Modifier.padding(top = 8.dp),
                    style = TextStyle(fontSize = 16.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            game.description?.let {
                OutlinedText(
                    it,
                    Sov.Slate200,
                    Modifier.padding(top = 12.dp),
                    style = TextStyle(fontSize = 18.sp, lineHeight = 27.sp),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // The hint over the ticker, bottom right: the band's one control and what it does.
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedText(
                "Press OK for details",
                Color.White,
                // Faded rather than removed, so the ticker does not move as the focus arrives.
                Modifier.graphicsLayer { alpha = if (focused) 1f else 0f },
                style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium),
            )
            // A cell even for one game: the band's only control, so the game is always reachable.
            Row(
                // The ticker is the band's focus group, not the band: the band reaches under the
                // dock, and a group that starts left of the dock is never a candidate for Right
                // out of it. Coming in lands on the game showing, not the nearest cell (which
                // would change the game on the way in).
                Modifier.focusProperties { onEnter = { cells[current].requestFocus() } }
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                games.forEachIndexed { i, g ->
                    key(g.id) {
                        TickerCell(
                            current = i == current,
                            label = "Go to slide ${i + 1}",
                            modifier = Modifier.focusRequester(cells[i])
                                // Left off the first cell is the dock's, named: the nearest
                                // thing on the left is a card under it, a row down.
                                .focusProperties { if (i == 0 && dock != null) left = dock }
                                .remembersFocus(memory, "hero:$i", initial = i == current),
                            onFocused = {
                                onIndex(i, true)
                                // The hero is the top of the page: focusing it shows all of it.
                                onFocus()
                            },
                            onOpen = { onDetails(g, "hero:$i") },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The hero's artwork for the game at [index]: under the dock, dimmed so the copy reads, and
 * faded into the page at its foot, whatever the page's background is, rather than ending in an
 * edge. Drawn behind the page, which moves it with its scroll.
 */
@Composable
private fun HeroBackdrop(
    games: List<Game>,
    index: Int,
    /** Cross-fade to the game at [index]; false changes it at once. */
    fades: Boolean,
    systems: Map<String, SystemSummary>,
    modifier: Modifier = Modifier,
) {
    if (games.isEmpty()) return
    val game = games[index.coerceIn(0, games.size - 1)]
    Box(modifier.fillMaxWidth().height(HERO_HEIGHT).fadeOut(from = 0.6f)) {
        // Changing game cross-fades; only the outgoing and incoming slides are ever composed.
        Crossfade(
            game,
            animationSpec = if (fades) tween(700) else snap(),
            label = "hero",
        ) { g ->
            Slide(g, systems[g.system])
        }
        Box(Modifier.fillMaxSize().drawBehind { drawRect(HeroShade) })
    }
}

/**
 * The backdrop's shade, in one pass over the band: the page's colour at 45% over the whole picture
 * (so the copy reads) with black under the copy, 80% at the left edge and gone by the middle. The
 * stops are the two layers it replaces, composited: two band-sized passes on every frame, before.
 */
private val HeroShade = Brush.horizontalGradient(
    0f to Color(0xE3010102),
    0.275f to Color(0xAB040507),
    0.55f to Sov.Surface.copy(alpha = 0.45f),
    1f to Sov.Surface.copy(alpha = 0.45f),
)

/**
 * One ticker cell, Sovereign's: a bar that is the focus mark itself (the accent while focused),
 * white for the game showing, faint for the rest. Arriving on it shows its game; A or OK opens
 * that game's details.
 */
@Composable
private fun TickerCell(
    current: Boolean,
    label: String,
    modifier: Modifier,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    // Read in the draw lambda: moving along the ticker repaints a bar, it recomposes nothing.
    val focused = source.collectIsFocusedAsState()
    val rest = if (current) Color.White else Color.White.copy(alpha = 0.3f)
    Box(
        modifier
            .onFocusChanged { if (it.isFocused) onFocused() }
            .semantics { contentDescription = label }
            .clickable(source, null, onClick = onOpen)
            .size(width = 28.dp, height = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 28.dp, height = 6.dp).drawBehind {
                val r = size.minDimension / 2f
                drawRoundRect(
                    if (focused.value) Sov.Accent else rest,
                    cornerRadius = CornerRadius(r, r),
                )
            },
        )
    }
}
