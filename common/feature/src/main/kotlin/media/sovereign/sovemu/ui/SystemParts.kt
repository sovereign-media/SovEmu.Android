package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import media.sovereign.sovemu.Load
import media.sovereign.sovemu.SovEmuApi
import media.sovereign.sovemu.attempt
import media.sovereign.sovemu.core.AUTO_SLOT
import media.sovereign.sovemu.core.CollectionsModel
import media.sovereign.sovemu.core.DEFAULT_BOX_ASPECT
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameFilters
import media.sovereign.sovemu.core.GameIndex
import media.sovereign.sovemu.core.GamePatch
import media.sovereign.sovemu.core.GameSort
import media.sovereign.sovemu.core.ListFilter
import media.sovereign.sovemu.core.PlayedFilter
import media.sovereign.sovemu.core.SaveSlot
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.artFills
import media.sovereign.sovemu.core.esrbInfo
import media.sovereign.sovemu.core.formatAgo
import media.sovereign.sovemu.core.formatSize
import media.sovereign.sovemu.core.graphql.type.EsrbRating
import media.sovereign.sovemu.core.graphql.type.PartKind
import media.sovereign.sovemu.core.jumpStops
import media.sovereign.sovemu.core.jumpTo
import media.sovereign.sovemu.core.letterOf
import media.sovereign.sovemu.core.maxPlayers
import media.sovereign.sovemu.core.nextPatch
import media.sovereign.sovemu.core.shotAspect
import media.sovereign.sovemu.core.starsText
import media.sovereign.sovemu.core.year

/** How long the jump strip rests on a letter before the grid follows it. */
const val FOLLOW_DELAY_MS = 300L

// Saved as "key=value" lines, one per pick, so a value with any characters survives.
val FiltersSaver: Saver<GameFilters, Any> = listSaver(
    save = { f ->
        listOfNotNull(
            f.played?.let { "played=${it.name}" },
            "favourites=${f.favourites}",
            f.minPlayers?.let { "players=$it" },
            f.minStars?.let { "stars=$it" },
        ) + f.esrb.map { "esrb=${it.rawValue}" } +
            ListFilter.entries.flatMap { l -> l.selected(f).map { "${l.name}=$it" } }
    },
    restore = { lines ->
        val pairs = lines.map { it.substringBefore('=') to it.substringAfter('=') }
        fun all(key: String) = pairs.filter { it.first == key }.mapTo(LinkedHashSet()) { it.second }
        fun one(key: String) = pairs.firstOrNull { it.first == key }?.second
        ListFilter.entries.fold(
            GameFilters(
                played = one("played")?.let(PlayedFilter::valueOf),
                favourites = one("favourites").toBoolean(),
                minPlayers = one("players")?.toIntOrNull(),
                minStars = one("stars")?.toDoubleOrNull(),
                esrb = all("esrb").mapTo(LinkedHashSet(), EsrbRating::safeValueOf),
            ),
        ) { f, l -> l.with(f, all(l.name)) }
    },
)

@Composable
fun SortChip(sort: GameSort, onSort: (GameSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Chip(sort.label, Lucide.ArrowDownAZ, { expanded = true })
        SovMenu(expanded, { expanded = false }) {
            for (s in GameSort.entries) {
                DropdownMenuItem(
                    text = { Text(s.label, fontSize = 14.sp) },
                    onClick = {
                        expanded = false
                        onSort(s)
                    },
                    leadingIcon = {
                        Box(Modifier.size(14.dp)) {
                            if (s == sort) LucideIcon(Lucide.Check, size = 14.dp)
                        }
                    },
                    colors = MenuDefaults.itemColors(textColor = Sov.Slate200),
                    modifier = Modifier.height(40.dp),
                )
            }
        }
    }
}

/** A cover in the grid. Reading only its own game keeps a focus move to two recompositions. */
@Composable
fun CoverCard(
    game: Game,
    system: SystemSummary,
    memory: FocusMemory,
    isOpen: Boolean,
    initial: Boolean,
    onOpen: () -> Unit,
) {
    val brush = remember(system.color) { tile(system.colour()) }
    val shape = RoundedCornerShape(12.dp)
    // The card takes the shape of the system's boxes; art of another shape is shown whole.
    val aspect = system.boxAspect.toFloat().takeIf { it > 0f } ?: DEFAULT_BOX_ASPECT
    // The server gives the art's shape; art it has not measured yet is measured once it loads.
    val art = game.thumb ?: game.imageSmall
    val artAspect = (if (game.thumb != null) game.thumbAspect else game.imageAspect)?.toFloat()
    var measured by remember(game.id) { mutableStateOf(true) }
    val fills = if (artAspect != null) artFills(artAspect, aspect) else measured
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusCard(
            onOpen,
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .remembersFocus(memory, "game:${game.id}", initial)
                .borderIf(isOpen, 2.dp, Sov.Accent, shape),
            12.dp,
        ) {
            // The tile and title are only a stand-in: once the cover is drawn they are not (a
            // cover hides them anyway, and drawing them under it costs fill rate on every frame).
            // Read only while drawing: a cover that loads redraws the card and recomposes nothing
            // (a card scrolled into view was composed twice, tile, title and all).
            val loaded = remember(game.id) { mutableStateOf(false) }
            var failed by remember(game.id) { mutableStateOf(false) }
            Box(
                Modifier.fillMaxSize().drawBehind { if (!loaded.value) drawRect(brush) },
                contentAlignment = Alignment.Center,
            ) {
                // The title stands in for art there is not, never while a cover loads (it is
                // gone a frame later, and four lines of it cost a layout).
                if (art == null || failed) {
                    Text(
                        game.title,
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Art(
                    art,
                    Modifier.fillMaxSize(),
                    scale = if (fills) ContentScale.Crop else ContentScale.Fit,
                    onLoaded = { loaded.value = it },
                    onFailed = { failed = true },
                    onShape = if (artAspect == null) {
                        { measured = artFills(it, aspect) }
                    } else {
                        null
                    },
                )
                // Several discs (disks, tapes…): a pill top left, as the web's.
                if (game.discs > 1) {
                    Row(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .height(24.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.7f))
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        LucideIcon(partIcon(game.partKind), size = 14.dp)
                        Text(
                            "${game.discs}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (game.playCount > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        LucideIcon(Lucide.CircleCheck, size = 16.dp)
                    }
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
            val players = maxPlayers(game.players)
            val line = (game.year ?: game.tags.firstOrNull() ?: system.short) +
                if (players != null && players >= 2) " · $players players" else ""
            Text(
                withRelease(game.release, line, first = true),
                color = Sov.Slate400,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A game's details in a panel on the right edge, over the grid (which never reflows for it):
 * artwork, facts, Continue / Start over or Play, the description, saves and play history. It
 * takes the focus when it opens (Continue, else Play) and keeps it until it closes: the grid
 * behind cannot be navigated meanwhile. The D-pad scrolls on past the last button to read the
 * description, and back up to the title ([readingScroll]). Back closes it and the focus returns to the card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GamePanel(
    game: Game?,
    system: SystemSummary,
    slots: List<SaveSlot>,
    auto: Boolean,
    onClose: () -> Unit,
    onPlay: (Start) -> Unit,
    onFavourite: () -> Unit,
    onCollections: () -> Unit,
    modifier: Modifier = Modifier,
    patches: List<GamePatch> = emptyList(),
    onPatch: (GamePatch?) -> Unit = {},
    notice: String? = null,
    backToCollections: Int = 0,
    trapFocus: Boolean = true,
) {
    val first = remember { FocusRequester() }
    val collections = remember { FocusRequester() }
    LaunchedEffect(backToCollections) {
        if (backToCollections == 0) return@LaunchedEffect
        withFrameNanos { }
        runCatching { collections.requestFocus() }
    }
    val scope = rememberCoroutineScope()
    SidePanel(game, onClose, first, modifier, trapFocus = trapFocus) { g ->
        Box {
            PanelArt(g, system)
            PanelClose(onClose, Modifier.align(Alignment.TopEnd))
        }
        val scroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f)
                // The D-pad reads on past the last button (the description, the history).
                .readingScroll(scroll)
                .verticalScroll(scroll)
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        g.title,
                        color = Color.White,
                        fontSize = 24.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Black,
                    )
                    g.release?.let {
                        Text(
                            it,
                            color = Sov.Amber200,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (g.tags.isNotEmpty()) {
                        Text(
                            g.tags.joinToString(" · "),
                            color = Sov.Slate500,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    FlowRow(
                        Modifier.padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        g.year?.let { Fact(Lucide.CalendarDays, it) }
                        (g.developer ?: g.publisher)?.let { Fact(Lucide.Building2, it) }
                        g.genre?.let { Fact(Lucide.Tag, it) }
                        maxPlayers(g.players)?.let {
                            Fact(Lucide.Users, if (it == 1) "1 player" else "${g.players} players")
                        }
                        if (g.discs > 1) Fact(Lucide.Disc3, "${g.discs} discs")
                        g.rating?.let { Fact(Lucide.Star, starsText(it)) }
                        if (g.modes.isNotEmpty()) Fact(Lucide.Gamepad2, g.modes.joinToString(", "))
                        if (g.series.isNotEmpty()) Fact(Lucide.Library, g.series.joinToString(", "))
                        if (g.themes.isNotEmpty()) {
                            Fact(Lucide.Sparkles, g.themes.joinToString(", "))
                        }
                    }
                }
                g.esrb?.let { rating -> g.esrbBadgeUrl?.let { EsrbBadge(rating, it) } }
            }
            // Back on the first buttons, the title above them shows again.
            Row(
                Modifier.onFocusChanged {
                    if (it.hasFocus) scope.launch { scroll.animateScrollTo(0) }
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (auto) {
                    SovButton(
                        "Continue",
                        { onPlay(Start.Continue) },
                        Modifier.focusRequester(first),
                        icon = Lucide.Play,
                        filledIcon = true,
                    )
                    SovButton(
                        "Start over",
                        { onPlay(Start.New) },
                        variant = Variant.Outline,
                        icon = Lucide.RotateCcw,
                    )
                } else {
                    SovButton(
                        "Play",
                        { onPlay(Start.New) },
                        Modifier.focusRequester(first),
                        icon = Lucide.Play,
                        filledIcon = true,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SovButton(
                    if (g.favourite) "Favourite" else "Add to favourites",
                    onFavourite,
                    variant = Variant.Outline,
                    icon = Lucide.Heart,
                    large = false,
                    iconTint = if (g.favourite) Sov.Red300 else null,
                )
                SovButton(
                    "Collections",
                    onCollections,
                    Modifier.focusRequester(collections),
                    variant = Variant.Outline,
                    icon = Lucide.ListPlus,
                    large = false,
                )
            }
            // A, again and again, steps through the original and each patch: one button,
            // no menu to navigate on a remote.
            if (patches.isNotEmpty()) {
                SovButton(
                    "Patch: ${g.patch ?: "Original"}",
                    { onPatch(nextPatch(patches, g.patch)) },
                    variant = Variant.Outline,
                    icon = Lucide.FileDiff,
                    large = false,
                )
            }
            notice?.let { Text(it, color = Sov.Red300, fontSize = 14.sp) }
            g.description?.let {
                Text(it, color = Sov.Slate300, fontSize = 14.sp, lineHeight = 22.sp)
            }
            if (slots.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Eyebrow("Start from a save")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (s in slots.sortedBy { it.slot }) {
                            SaveThumb(s) { onPlay(Start.FromSlot(s.slot)) }
                        }
                    }
                }
            }
            val now = remember(g.id) { System.currentTimeMillis() / 1000 }
            val history = if (g.playCount > 0) {
                val last = formatAgo(GameIndex.playedAt(g.lastPlayedAt), now)
                "Played ${g.playCount}× · last $last"
            } else {
                "Not played yet"
            }
            Column(Modifier.padding(top = 4.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
                Text(
                    "$history · ${g.path} · ${formatSize(g.size)}",
                    color = Sov.Slate500,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun PanelArt(g: Game, system: SystemSummary) {
    val brush = remember(system.color) { tile(system.colour()) }
    Box(Modifier.fillMaxWidth().aspectRatio(16 / 9f)) {
        // Its video snap, after a moment, under the artwork as it fades out (muted: the menus'
        // music plays on). The video is below the window, so the cover is drawn over it.
        VideoSnap(g.video, Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(brush), contentAlignment = Alignment.Center) {
                Text(
                    system.short,
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 60.sp,
                    fontWeight = FontWeight.Black,
                )
                // A vertical screenshot (an upright arcade game) would leave a strip of itself if
                // it filled the frame: it is shown whole, over a blur of itself (a 32-pixel
                // decode drawn up to size, not a RenderEffect, which TVs pay for every frame).
                val upright = g.image != null && (g.imageAspect ?: (4.0 / 3)) < 1.0
                if (upright) {
                    Art(
                        g.image,
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = 1.1f
                            scaleY = 1.1f
                        },
                        sizePx = 32,
                    )
                }
                Art(
                    g.image ?: g.cover ?: g.thumb,
                    Modifier.fillMaxSize(),
                    scale = if (g.image != null &&
                        !upright
                    ) {
                        ContentScale.Crop
                    } else {
                        ContentScale.Fit
                    },
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.5f)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Sov.Surface.copy(alpha = 0.8f)),
                    ),
                ),
        )
        if (g.image != null && (g.cover ?: g.thumb) != null) {
            Art(
                g.cover ?: g.thumb,
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, bottom = 12.dp)
                    .fillMaxHeight(0.5f)
                    .aspectRatio(3 / 4f)
                    .clip(RoundedCornerShape(6.dp)),
                scale = ContentScale.Fit,
            )
        }
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    LucideIcon(icon, tint = Sov.Slate500, size = 16.dp)
    Text(text, color = Sov.Slate300, fontSize = 14.sp)
}

/** A save, as a button that starts the game from it: its screenshot, slot and age. */
@Composable
private fun SaveThumb(s: SaveSlot, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val now = remember { System.currentTimeMillis() / 1000 }
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier
            .width(112.dp)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                // The shot's own shape, as the player shows the game.
                .aspectRatio(shotAspect(s.screenshotAspect))
                .focusHalo({ focused }, 6.dp)
                .clip(shape)
                .background(Color.Black)
                .borderIf(!focused, 1.dp, Color.White.copy(alpha = 0.1f), shape),
            contentAlignment = Alignment.Center,
        ) {
            s.screenshotUrl?.let { Screenshot(it, s.screenshotAspect, Modifier.fillMaxSize()) }
            if (focused) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LucideIcon(PlayFilled, size = 22.dp)
                }
            }
        }
        Text(
            if (s.slot == AUTO_SLOT) "Auto save" else "Slot ${s.slot}",
            color = if (focused) Color.White else Sov.Slate300,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(formatAgo(s.savedAt.toLong(), now), color = Sov.Slate500, fontSize = 11.sp)
    }
}

/**
 * Search and filters, in a drawer from the right, as the web client's: search, then dropdowns
 * with one choice (played, favourites, players, rating) and with any number of values (age
 * rating, genres, play modes, series, themes), each listing only what these games have.
 */
@Composable
fun FilterDrawer(
    index: GameIndex,
    query: String,
    onQuery: (String) -> Unit,
    filters: GameFilters,
    onFilters: (GameFilters) -> Unit,
    onClose: () -> Unit,
    /** The surface's search field, for [query]. */
    search: @Composable () -> Unit,
) {
    val lists = remember(index) {
        ListFilter.entries.associateWith { index.valueCounts.getValue(it).take(MAX_VALUES) }
    }
    val n = filters.count + if (query.isNotBlank()) 1 else 0
    val first = remember { FocusRequester() }
    // Drawn in the page's own window (a Dialog window loses Back on some TVs): Back closes it,
    // and the focus cannot leave it for the grid behind.
    BackHandler(onBack = onClose)
    DimNavEffect(true, onClose)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = SCRIM_ALPHA))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClose)
            .onPreviewKeyEvent { e ->
                if (
                    e.type == KeyEventType.KeyDown &&
                    (e.key == Key.ButtonStart || e.key == Key.Menu)
                ) {
                    onClose()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .widthIn(max = 384.dp)
                .fillMaxWidth()
                .background(Sov.Surface.copy(alpha = 0.97f))
                .border(1.dp, Color.White.copy(alpha = 0.1f))
                .clickable(remember { MutableInteractionSource() }, null) {}
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
        ) {
            Row(
                Modifier
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LucideIcon(Lucide.SlidersHorizontal)
                Text(
                    "Filters",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (n > 0) {
                    Text(
                        "$n on",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Sov.Accent)
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                }
                Box(Modifier.weight(1f))
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { LucideIcon(Lucide.X, tint = Sov.Slate400) }
            }
            Box(
                Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.1f)),
            )
            ScrollsMinimally {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    search()
                    // The first choice takes the focus: a TV's D-pad passes over the search box
                    // until A, and a phone's keyboard waits for a tap.
                    val head = Modifier.focusRequester(first)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ChoiceField(
                            "Played",
                            PLAYED_OPTIONS,
                            filters.played,
                            { onFilters(filters.copy(played = it)) },
                            head.weight(1f),
                        )
                        ChoiceField(
                            "Favourites",
                            FAVOURITE_OPTIONS,
                            filters.favourites,
                            { onFilters(filters.copy(favourites = it)) },
                            Modifier.weight(1f),
                        )
                    }
                    if (index.knowsPlayers || index.knowsRatings) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (index.knowsPlayers) {
                                ChoiceField(
                                    "Players",
                                    PLAYER_OPTIONS,
                                    filters.minPlayers,
                                    { onFilters(filters.copy(minPlayers = it)) },
                                    Modifier.weight(1f),
                                )
                            }
                            if (index.knowsRatings) {
                                ChoiceField(
                                    "Rating",
                                    STAR_OPTIONS,
                                    filters.minStars,
                                    { onFilters(filters.copy(minStars = it)) },
                                    Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    if (index.esrbCounts.isNotEmpty()) {
                        MultiSelectField(
                            "Age rating (ESRB)",
                            index.esrbCounts.mapNotNull { (r, count) ->
                                esrbInfo(r)?.let {
                                    FilterOption(r, "${it.name} (${it.code})", count)
                                }
                            },
                            filters.esrb,
                            { onFilters(filters.copy(esrb = it)) },
                        )
                    }
                    for ((list, values) in lists) {
                        if (values.isEmpty()) continue
                        MultiSelectField(
                            list.label,
                            values.map { (v, count) -> FilterOption(v, v, count) },
                            list.selected(filters),
                            { onFilters(list.with(filters, it)) },
                        )
                    }
                    if (
                        !index.knowsPlayers && !index.knowsRatings &&
                        lists.values.all { it.isEmpty() }
                    ) {
                        Text(
                            "Rating, player, genre and series filters appear once game " +
                                "information has been fetched for these games.",
                            color = Sov.Slate500,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
            if (n > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.1f)),
                )
                Row(
                    Modifier
                        .padding(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            onFilters(GameFilters())
                            onQuery("")
                        }
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LucideIcon(Lucide.X, tint = Sov.Slate400, size = 16.dp)
                    Text("Clear search and filters", color = Sov.Slate400, fontSize = 14.sp)
                }
            }
        }
    }
}

/** The most values a list filter's menu offers: past that it is easier to search. */
private const val MAX_VALUES = 60

private val PLAYED_OPTIONS = listOf<FilterOption<PlayedFilter?>>(
    FilterOption<PlayedFilter?>(null, "Any"),
    FilterOption(PlayedFilter.PLAYED, "Played before"),
    FilterOption(PlayedFilter.UNPLAYED, "Not played yet"),
)
private val FAVOURITE_OPTIONS = listOf(
    FilterOption(false, "Any"),
    FilterOption(true, "Favourites only"),
)
private val PLAYER_OPTIONS = listOf<FilterOption<Int?>>(
    FilterOption<Int?>(null, "Any"),
    FilterOption(2, "2 or more"),
    FilterOption(3, "3 or more"),
    FilterOption(4, "4 or more"),
)
private val STAR_OPTIONS = listOf<FilterOption<Double?>>(
    FilterOption<Double?>(null, "Any"),
    FilterOption(3.0, "3 stars or more"),
    FilterOption(4.0, "4 stars or more"),
    FilterOption(4.5, "4.5 stars or more"),
)

/** Jump to a letter: a carousel of letter discs, the current one large in the middle. */
@Composable
fun JumpStrip(
    stops: List<String>,
    index: Int,
    onIndex: (Int) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onCancel)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Sov.Surface.copy(alpha = 0.5f))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onCancel),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .focusRequester(focus)
                .focusProperties { onExit = { cancelFocusChange() } }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> {
                            onIndex((index - 1).coerceAtLeast(0))
                            true
                        }

                        Key.DirectionRight -> {
                            onIndex((index + 1).coerceAtMost(stops.lastIndex))
                            true
                        }

                        Key.DirectionCenter, Key.Enter, Key.ButtonA, Key.NumPadEnter -> {
                            onCommit()
                            true
                        }

                        else -> false
                    }
                }
                .focusable()
                .clip(CircleShape)
                .background(Sov.Surface.copy(alpha = 0.95f))
                .border(1.dp, Color.White.copy(alpha = 0.1f), CircleShape)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(enabled = index > 0) { onIndex(index - 1) },
                contentAlignment = Alignment.Center,
            ) {
                if (index > 0) LucideIcon(Lucide.ChevronLeft, tint = Sov.Slate400)
            }
            Row(
                Modifier.width(152.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            ) {
                for (i in (index - 3).coerceAtLeast(0) until index) Disc(stops[i]) { onIndex(i) }
            }
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Sov.Accent.copy(alpha = 0.2f))
                    .border(2.dp, Sov.Accent, CircleShape)
                    .clickable(onClick = onCommit),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stops[index],
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(Modifier.width(152.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in index + 1..(index + 3).coerceAtMost(stops.lastIndex)) {
                    Disc(stops[i]) { onIndex(i) }
                }
            }
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(enabled = index < stops.lastIndex) { onIndex(index + 1) },
                contentAlignment = Alignment.Center,
            ) {
                if (index < stops.lastIndex) LucideIcon(Lucide.ChevronRight, tint = Sov.Slate400)
            }
        }
    }
}

@Composable
private fun Disc(stop: String, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
) {
    Text(stop, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
}

/** The icon for what a multi-part game's files are: a disc, a floppy, a cassette or a stack. */
fun partIcon(kind: PartKind?): androidx.compose.ui.graphics.vector.ImageVector = when (kind) {
    PartKind.DISK, PartKind.SIDE -> Lucide.Save
    PartKind.TAPE -> Lucide.CassetteTape
    PartKind.PART -> Lucide.Layers
    else -> Lucide.Disc3
}
