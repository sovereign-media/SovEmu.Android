package media.sovereign.sovemu.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.CardArtKind
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameIndex
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.badge
import media.sovereign.sovemu.core.cardArt
import media.sovereign.sovemu.core.cardAspect
import media.sovereign.sovemu.core.formatAgo
import media.sovereign.sovemu.core.game

// Home's pieces that the TV and the phone draw alike: a titled row, a game's and a system's card,
// and a featured game's backdrop. Each surface lays out its own Home and hero around them.

/**
 * A titled, horizontally scrolling row; focus comes back to the card it left from. Home's rows,
 * and Search's (a row per system).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(modifier) {
        SectionTitle(title, icon, Modifier.padding(horizontal = 32.dp).padding(bottom = 4.dp))
        LazyRow(
            Modifier.fillMaxWidth().focusRestorer(),
            state = state,
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}

/** A game: box art (portrait), or where the player left off (landscape, [wide]). */
@Composable
fun GameCard(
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
                // Read only while drawing: a cover that loads redraws the card and recomposes
                // nothing (a card scrolled into view was composed twice, tile and all).
                val covered = remember(game.id) { mutableStateOf(false) }
                var failed by remember(game.id) { mutableStateOf(false) }
                Box(
                    Modifier.fillMaxSize().drawBehind { if (!covered.value) drawRect(brush) },
                    contentAlignment = Alignment.Center,
                ) {
                    // The system's short name stands in for art there is not, never while a
                    // cover loads (it is gone a frame later, and costs a layout).
                    if (art == null || failed || !crop) {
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
                        onLoaded = { if (crop) covered.value = it },
                        onFailed = { failed = true },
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
fun SystemCard(s: SystemSummary, memory: FocusMemory, onOpen: () -> Unit) {
    val brush = remember(s.color) { tile(s.colour(), 0.35f) }
    Column(Modifier.width(224.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusCard(
            onOpen,
            Modifier.fillMaxWidth().height(128.dp).remembersFocus(memory, "system:${s.id}"),
            corner = 16.dp,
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

/** One featured game's backdrop: its screenshot, else its box art blurred behind a sharp copy. */
@Composable
fun Slide(game: Game, system: SystemSummary?) {
    val c = system?.colour() ?: Sov.Accent
    val brush = remember(c) { tile(c, 0.25f) }
    // The tile only until a screenshot covers it, read while drawing: under a loaded screenshot it
    // was a band-sized fill on every frame for nothing.
    val shown = remember(game.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().drawBehind { if (!shown.value) drawRect(brush) }) {
        if (game.image != null) {
            Art(game.image, Modifier.fillMaxSize(), onLoaded = { shown.value = it })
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
            // The sharp cover beside it, where the screen is wide enough to show both.
            if (LocalForm.current.wide) {
                Box(
                    Modifier.fillMaxSize().padding(end = 64.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Art(
                        game.cover ?: game.thumb,
                        Modifier.fillMaxHeight(0.7f).aspectRatio(3 / 4f)
                            .clip(RoundedCornerShape(8.dp)),
                        scale = ContentScale.Fit,
                    )
                }
            }
        }
    }
}
