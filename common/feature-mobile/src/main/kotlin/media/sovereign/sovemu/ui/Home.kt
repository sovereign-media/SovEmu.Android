package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import media.sovereign.sovemu.Load
import media.sovereign.sovemu.core.CardArtKind
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameIndex
import media.sovereign.sovemu.core.GamePatch
import media.sovereign.sovemu.core.HomeFeed
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.assetCacheKey
import media.sovereign.sovemu.core.badge
import media.sovereign.sovemu.core.byline
import media.sovereign.sovemu.core.cardArt
import media.sovereign.sovemu.core.cardAspect
import media.sovereign.sovemu.core.formatAgo
import media.sovereign.sovemu.core.game

private const val ADVANCE_MS = 9000L

/**
 * Home, as the web client's: a hero of featured games over rows of games to continue, systems
 * and recently added games. The D-pad moves between rows and along them; on the hero, left and
 * right change game and A opens its details. A "Continue playing" card opens a panel here (where the player
 * left off, Continue, Game details); any other game card opens the game's own panel, here over
 * Home (a system card opens its page). X searches every system.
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
            modifier.fillMaxWidth().aspectRatio(16 / 6.3f).background(Sov.Panel.copy(alpha = 0.4f)),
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
    val scroll = rememberScrollState()
    // The featured game showing, and the band's height: its copy and its artwork, drawn apart,
    // both follow them (the height is read only when the artwork is laid out).
    var heroIndex by rememberSaveable { mutableIntStateOf(0) }
    val heroHeight = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // The "Continue playing" game whose panel is open, kept across a game and Game details.
    var resumeId by rememberSaveable { mutableStateOf<Int?>(null) }
    val resume = remember(resumeId, feed) {
        resumeId?.let { id ->
            feed.recent.firstOrNull {
                it.id ==
                    id
            }
        }
    }
    // The game whose details panel is open over Home (the hero's Details, or Game details from
    // Continue), and the card the focus goes back to when it closes.
    var detailsId by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailsFrom by rememberSaveable { mutableStateOf("hero") }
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
    remember { if (resumeId != null || detailsId != null) memory.pending = null }
    fun closeResume() {
        val id = resumeId ?: return
        resumeId = null
        scope.launch {
            withFrameNanos { }
            memory.focus("recent:$id")
        }
    }
    BackHandler(enabled = resume != null, onBack = ::closeResume)
    Box(
        // X (the top face button) searches every system, as on the web.
        modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (resume == null && details == null && e.type == KeyEventType.KeyDown &&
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
        // under the dock is never a candidate for Right out of it (a keyboard or a remote).
        HeroBackdrop(
            feed.featured,
            heroIndex,
            byId,
            height = { heroHeight.intValue },
            modifier = Modifier.offset { IntOffset(0, -scroll.value) },
        )
        Column(
            Modifier.fillMaxSize()
                .padding(start = LocalNavInset.current)
                .verticalScroll(scroll)
                .padding(bottom = 112.dp),
        ) {
            val paused = details != null
            Hero(
                feed.featured,
                heroIndex,
                { heroIndex = it },
                { heroHeight.intValue = it },
                { scroll.value },
                byId,
                memory,
                systems.isEmpty(),
                paused,
                onFocus = {
                    scope.launch { scroll.animateScrollTo(0) }
                }, onDetails = { g ->
                    // The game's panel, here over Home: details never take the player away.
                    openDetails(g, "hero")
                }, onBrowse = { g -> byId[g.system]?.let { onSystem(it, null) } },
            )
            Column(
                Modifier.offset(y = (-32).dp),
                verticalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                if (feed.recent.isNotEmpty()) {
                    HomeRow("Continue playing", Lucide.History) {
                        itemsIndexed(feed.recent, key = { _, g -> g.id }) { _, g ->
                            GameCard(
                                g,
                                byId[g.system],
                                wide = true,
                                memory = memory,
                                key = "recent:${g.id}",
                            ) {
                                resumeId =
                                    g.id
                            }
                        }
                    }
                }
                if (feed.favourites.isNotEmpty()) {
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
                if (systems.isNotEmpty()) {
                    HomeRow("Systems", Lucide.Gamepad2) {
                        itemsIndexed(systems, key = { _, s ->
                            s.id
                        }) { _, s -> SystemCard(s, memory) { onSystem(s, null) } }
                    }
                }
                if (feed.added.isNotEmpty()) {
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
                if (feed.topRated.isNotEmpty()) {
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
                for (c in feed.collections) {
                    if (c.games.isEmpty()) continue
                    key(c.id) {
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
        }
        ContinuePanel(
            resume,
            resume?.let { byId[it.system] },
            onClose = ::closeResume,
            onPlay = { start -> resume?.let { onPlay(it, start) } },
            // The game's own panel, here over Home; closing it comes back to its card.
            onDetails = {
                resume?.let { g ->
                    resumeId = null
                    openDetails(g, "recent:${g.id}")
                }
            },
        )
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

/** The hero: featured games one at a time over their artwork, moving on by itself. */
@Composable
private fun Hero(
    games: List<Game>,
    index: Int,
    onIndex: (Int) -> Unit,
    /** The band's height in pixels, for the artwork drawn behind the page. */
    onHeight: (Int) -> Unit,
    /** The page's scroll, in pixels: the copy fades as it goes up under the wordmark. */
    scrolled: () -> Int,
    systems: Map<String, SystemSummary>,
    memory: FocusMemory,
    empty: Boolean,
    /** A panel is open over the hero: it stays on its game. */
    paused: Boolean,
    onFocus: () -> Unit,
    onDetails: (Game) -> Unit,
    onBrowse: (Game) -> Unit,
) {
    val form = LocalForm.current
    val n = games.size
    // The ends are ends: nothing wraps round, and moving on by itself stops at the last game.
    val go = { i: Int -> if (n > 0) onIndex(i.coerceIn(0, n - 1)) }
    LaunchedEffect(index, n, paused) {
        if (paused || index >= n - 1) return@LaunchedEffect
        delay(ADVANCE_MS)
        onIndex(index + 1)
    }
    val box = if (form.wide) {
        Modifier.fillMaxWidth().aspectRatio(
            16 / 6.3f,
        )
    } else {
        Modifier.fillMaxWidth().aspectRatio(1f)
    }.onSizeChanged { onHeight(it.height) }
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
    val game = games[index.coerceIn(0, n - 1)]
    val system = systems[game.system]
    val short = system?.short ?: game.system.uppercase()
    Box(
        box.pointerInput(n) {
            var dx = 0f
            detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
                if (kotlin.math.abs(dx) >
                    40
                ) {
                    go(index + if (dx < 0) 1 else -1)
                }
            }) { _, d -> dx += d }
        },
    ) {
        // The artwork is [HeroBackdrop], behind the page; the band is its copy and controls.
        // Faded as the page scrolls, so it is gone before it slides under the wordmark.
        Column(
            Modifier.align(Alignment.BottomStart).fadesWithScroll(scrolled).widthIn(max = 672.dp)
                .padding(
                    start = if (form.wide) 48.dp else 24.dp,
                    end = 48.dp,
                    // High enough that the rows below never crowd it.
                    bottom = if (form.wide) 112.dp else 80.dp,
                ),
        ) {
            // Outlined, so every line reads over any picture.
            OutlinedText(
                game.title,
                Color.White,
                style = TextStyle(
                    fontWeight = FontWeight.Black,
                    fontSize = if (form.wide) 44.sp else 30.sp,
                    lineHeight = if (form.wide) 48.sp else 34.sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                width = 4.dp,
            )
            system?.let {
                OutlinedText(
                    it.name,
                    Color.White,
                    Modifier.padding(top = 4.dp),
                    style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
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
                    style = TextStyle(fontSize = 14.sp),
                )
            }
            game.description?.let {
                OutlinedText(
                    it,
                    Sov.Slate300,
                    Modifier.padding(top = 12.dp),
                    style = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
                    maxLines = if (form.wide) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SovButton(
                    "Details",
                    {
                        onDetails(game)
                    },
                    variant = Variant.Light,
                    icon = Lucide.Info,
                    modifier = Modifier
                        .remembersFocus(memory, "hero", initial = false)
                        // The hero is the top of the page: focusing it shows all of it.
                        .onFocusChanged { if (it.isFocused) onFocus() }
                        .onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (it.key) {
                                // On the first game, left goes on to the dock.
                                Key.DirectionLeft -> if (index > 0) {
                                    go(index - 1)
                                    true
                                } else {
                                    false
                                }

                                // On the last, right goes nowhere.
                                Key.DirectionRight -> {
                                    go(index + 1)
                                    true
                                }

                                else -> false
                            }
                        },
                )
                if (true) {
                    SovButton("More $short games", {
                        onBrowse(game)
                    }, variant = Variant.Glass, icon = Lucide.LayoutGrid)
                }
            }
        }

        if (n > 1) {
            // An arrow only where there is a game to go to.
            if (form.wide && index > 0) {
                Arrow(
                    Lucide.ChevronLeft,
                    Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                ) {
                    go(index - 1)
                }
            }
            if (form.wide && index < n - 1) {
                Arrow(
                    Lucide.ChevronRight,
                    Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                ) {
                    go(index + 1)
                }
            }
            Row(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
                games.forEachIndexed { i, _ -> Dot(i == index) { go(i) } }
            }
        }
    }
}

/**
 * The hero's artwork for the game at [index], [height] pixels tall (the band's): under the dock,
 * and faded into the page at its foot, whatever the page's background is, rather than ending in
 * an edge. Drawn behind the page, which moves it with its scroll.
 */
@Composable
private fun HeroBackdrop(
    games: List<Game>,
    index: Int,
    systems: Map<String, SystemSummary>,
    height: () -> Int,
    modifier: Modifier = Modifier,
) {
    if (games.isEmpty()) return
    val game = games[index.coerceIn(0, games.size - 1)]
    Box(
        modifier
            .layout { measurable, constraints ->
                val h = height()
                val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, h))
                layout(constraints.maxWidth, h) { placeable.place(0, 0) }
            }
            .fadeOut(),
    ) {
        // Changing game cross-fades; only the outgoing and incoming slides are ever composed.
        Crossfade(game, animationSpec = tween(700), label = "hero") { g ->
            Slide(g, systems[g.system])
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.85f),
                    0.5f to Color.Black.copy(alpha = 0.35f),
                    1f to Color.Transparent,
                ),
            ),
        )
    }
}

/** One featured game's backdrop: its screenshot, else its box art blurred behind a sharp copy. */
@Composable
private fun Slide(game: Game, system: SystemSummary?) {
    val c = system?.colour() ?: Sov.Accent
    val brush = remember(c) { tile(c, 0.25f) }
    Box(Modifier.fillMaxSize().background(brush)) {
        if (game.image != null) {
            Art(game.image, Modifier.fillMaxSize())
        } else if (game.thumb != null) {
            // A blur for the price of a 32-pixel decode: drawn up to size, the bitmap's own
            // filtering smears it (RenderEffect blurs cost a full-screen pass on every frame).
            Art(
                game.thumb,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 1.1f
                    scaleY = 1.1f
                },
                alpha = 0.5f,
                sizePx = 32,
            )
            if (LocalForm.current.wide) {
                Box(
                    Modifier.fillMaxSize().padding(end = 64.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Art(
                        game.cover ?: game.thumb,
                        Modifier.fillMaxHeight(
                            0.7f,
                        ).aspectRatio(3 / 4f).clip(RoundedCornerShape(8.dp)),
                        scale = ContentScale.Fit,
                    )
                }
            }
        }
    }
}

@Composable
private fun Arrow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier,
    onClick: () -> Unit,
) = Box(
    modifier.size(
        40.dp,
    ).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)).clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
) {
    LucideIcon(icon, size = 24.dp)
}

@Composable
private fun Dot(current: Boolean, onClick: () -> Unit) {
    val width by animateDpAsState(if (current) 20.dp else 8.dp, label = "dot")
    Box(
        Modifier.height(24.dp).clickable(onClick = onClick).padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(
                width,
            ).height(
                8.dp,
            ).clip(CircleShape).background(Color.White.copy(alpha = if (current) 1f else 0.4f)),
        )
    }
}

/**
 * A titled, horizontally scrolling row; focus comes back to the card it left from. Home's rows,
 * and Search's (a row per system).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(modifier) {
        SectionTitle(title, icon, Modifier.padding(horizontal = 32.dp).padding(bottom = 4.dp))
        LazyRow(
            Modifier.fillMaxWidth().focusRestorer(),
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

/** A game: box art (portrait), or where the player left off (landscape, [wide]). */
@Composable
internal fun GameCard(
    game: Game,
    system: SystemSummary?,
    wide: Boolean,
    memory: FocusMemory,
    key: String,
    onOpen: () -> Unit,
) {
    val c = system?.colour() ?: Sov.Accent
    val brush = remember(c) { tile(c) }
    val short = system?.short ?: game.system.uppercase()
    // Only the Continue row (wide) shows where the player left off. A card is as tall as its
    // row's others and as wide as its art's shape makes it, so the art fills it; art whose shape
    // is not known yet sits whole in the usual card.
    val art = cardArt(game, wide)
    val aspect = cardAspect(art?.aspect, wide)
    val height = if (wide) GameCardDefaults.WideHeight else GameCardDefaults.PortraitHeight
    Column(
        Modifier.width(height * aspect),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FocusCard(
            onOpen,
            Modifier.fillMaxWidth().height(height).remembersFocus(memory, key),
        ) {
            if (art != null && art.kind == CardArtKind.Screenshot) {
                // Where the player left off: the whole frame, at the shape the player shows it.
                Screenshot(
                    art.path,
                    game.autoSave?.screenshotAspect,
                    Modifier.fillMaxSize(),
                    box = aspect,
                )
            } else {
                // Art that fills the card hides the tile; art fitted inside it leaves it showing.
                val crop = wide || art?.aspect != null
                var covered by remember(game.id) { mutableStateOf(false) }
                Box(
                    Modifier.fillMaxSize().then(
                        if (covered) Modifier else Modifier.background(brush),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!covered) {
                        Text(
                            short,
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    Art(
                        art?.path,
                        Modifier.fillMaxSize(),
                        scale = if (crop) ContentScale.Crop else ContentScale.Fit,
                        onLoaded = { if (crop) covered = it },
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 2.dp)) {
            Text(
                game.title,
                color = Sov.Slate100,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val ago = remember(game.lastPlayedAt, wide) {
                if (wide) {
                    game.lastPlayedAt?.let {
                        " · " +
                            formatAgo(GameIndex.playedAt(it), System.currentTimeMillis() / 1000)
                    }
                        ?: ""
                } else {
                    ""
                }
            }
            Text(
                // The system by its name; the short name is only the art tile's stand-in.
                withRelease(game.release, (system?.name ?: short) + ago, first = false),
                color = Sov.Slate400,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SystemCard(s: SystemSummary, memory: FocusMemory, onOpen: () -> Unit) {
    val brush = remember(s.color) { tile(s.colour(), 0.35f) }
    Column(Modifier.width(224.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusCard(
            onOpen,
            Modifier.fillMaxWidth().height(128.dp).remembersFocus(memory, "system:${s.id}"),
            shape = RoundedCornerShape(16.dp),
        ) {
            Box(
                Modifier.fillMaxSize().background(
                    brush,
                ).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val photo = s.photoUrl
                if (photo == null) {
                    Text(
                        s.short,
                        color = Color.White,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Black,
                    )
                } else {
                    // The server's photo of the hardware on the right, the short name on the left,
                    // as on the web.
                    Text(
                        s.short,
                        color = Color.White,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                    )
                    Art(
                        photo,
                        Modifier.align(
                            Alignment.BottomEnd,
                        ).padding(8.dp).fillMaxWidth(0.58f).fillMaxHeight(0.76f),
                        scale = ContentScale.Fit,
                    )
                }
                s.badge()?.let {
                    Text(
                        it,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(
                            Alignment.BottomEnd,
                        ).padding(12.dp, 8.dp).clip(RoundedCornerShape(4.dp))
                            .background(
                                Color.Black.copy(alpha = 0.6f),
                            ).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 2.dp)) {
            Text(
                s.name,
                color = Sov.Slate100,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${s.manufacturer} · ${s.year} · " +
                    "${s.gameCount} game${if (s.gameCount == 1) "" else "s"}",
                color = Sov.Slate400,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
    }
}
