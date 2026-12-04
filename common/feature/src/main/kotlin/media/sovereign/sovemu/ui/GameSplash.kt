package media.sovereign.sovemu.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import media.sovereign.sovemu.core.ForwardOnly
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GameStart
import media.sovereign.sovemu.core.LoadingBackground
import media.sovereign.sovemu.core.StartScreen
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.starsText
import media.sovereign.sovemu.core.year

// The loading screen: the game over its picture with the start's progress, and the overlay it
// shares with the in-game menu.

/**
 * While the game loads (#243, as the web's `LoadingScreen`): a darkened picture behind
 * ([background]: the save being continued, the game, its box blurred, or the system's colour)
 * under the [GameOverlay], with the bar dead centre saying what the start is doing and a spinner
 * bottom right, which a failure replaces with the alert. Continue / Start over, when asked, is
 * centred in the bar's place. While the menu is [covered] over it, only the picture is drawn:
 * the menu brings the overlay.
 */
@Composable
internal fun Splash(
    game: Game,
    system: SystemSummary,
    screen: StartScreen,
    choice: CompletableDeferred<Start>?,
    background: LoadingBackground?,
    status: String?,
    network: String?,
    covered: Boolean,
) {
    val colour = system.colour()
    val failed = screen.fraction == null
    Box(Modifier.fillMaxSize()) {
        when {
            background == null -> {
                val brush = remember(colour) { tile(colour, 0.25f) }
                Box(Modifier.fillMaxSize().background(brush))
            }

            // Box art is not a picture of the game: a 32 px copy, scaled up, blurs it into a
            // backdrop (no blur effect: TVs are fill-rate bound).
            background.blurred -> Art(background.url, Modifier.fillMaxSize(), sizePx = 32)

            else -> Art(
                background.url,
                Modifier.fillMaxSize(),
                filterQuality = if (background.pixelated) {
                    FilterQuality.None
                } else {
                    FilterQuality.Low
                },
            )
        }
        if (covered) return@Box
        GameOverlay(
            game,
            system,
            status,
            network,
            corner = {
                if (failed) {
                    LucideIcon(Lucide.CircleAlert, tint = Sov.Red300, size = 40.dp)
                } else {
                    CircularProgressIndicator(
                        Modifier.size(40.dp),
                        color = Color.White.copy(alpha = 0.8f),
                        strokeWidth = 3.dp,
                    )
                }
            },
        ) {
            if (choice == null) {
                StartProgress(screen, failed, Modifier.align(Alignment.Center))
            } else {
                val first = remember { FocusRequester() }
                // Once, as the question shows: Continue is where the player starts.
                LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SovButton(
                        "Continue",
                        { choice.complete(Start.Continue) },
                        Modifier.focusRequester(first),
                        icon = Lucide.Play,
                        filledIcon = true,
                    )
                    SovButton(
                        "Start over",
                        { choice.complete(Start.New) },
                        variant = Variant.Outline,
                        icon = Lucide.RotateCcw,
                    )
                }
            }
        }
    }
}

/**
 * The loading screen's overlay, shared with the in-game menu: a scrim over whatever is behind
 * (the loading picture, or the paused game's own frame), the game top left (its title and
 * stars, its system and year) with where the player is ([network]) in a chip top right, the
 * stream's [status] bottom left with [corner] bottom right (the spinner), and [content] (the
 * start's bar, or the menu's panel) in the TV-safe area between.
 */
@Composable
internal fun GameOverlay(
    game: Game,
    system: SystemSummary,
    status: String?,
    network: String?,
    modifier: Modifier = Modifier,
    corner: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit = {},
) {
    // An even scrim, deeper along the top and the bottom where the text sits: 55%, and about
    // 80% at either edge. One full-screen pass: it was three (an even layer, and a band at the
    // top and the bottom over it), which, all black, composite to this one gradient exactly.
    Box(modifier.fillMaxSize().drawBehind { drawRect(SCRIM_SHADE) }) {
        // TV-safe insets on a TV (about 5% of the screen), and a margin on a phone.
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val across = max(24.dp, maxWidth * 0.05f)
            val down = max(24.dp, maxHeight * 0.05f)
            Box(Modifier.fillMaxSize().padding(horizontal = across, vertical = down)) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        // The title, then its rating: a long title gives way, not the stars.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                game.title,
                                color = Color.White,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            game.rating?.let { Rating(it) }
                        }
                        // The system by its name, and the year.
                        Text(
                            listOfNotNull(system.name, game.year).joinToString(" · "),
                            color = Sov.Slate400,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    network?.let {
                        Spacer(Modifier.width(24.dp))
                        NetworkChip(it)
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(Modifier.weight(1f)) {
                        status?.let { Text(it, color = Sov.Slate500, fontSize = 13.sp) }
                    }
                    Spacer(Modifier.width(24.dp))
                    corner()
                }
                content()
            }
        }
    }
}

/** A game's score, as the details panel gives it: a star and "4 out of 5". */
@Composable
private fun Rating(rating: Double, modifier: Modifier = Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LucideIcon(Lucide.Star, tint = Sov.Amber200, size = 20.dp)
        Text(starsText(rating), color = Sov.Slate300, fontSize = 16.sp, maxLines = 1)
    }
}

/**
 * Where the player is, `Home network` or `Remote`, once the worker has checked the connection:
 * a chip of its own, so the detail line keeps to what the start is doing.
 */
@Composable
private fun NetworkChip(label: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        color = Sov.Slate100,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.6f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), shape)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** The bar, what the start is doing and its detail, then how to leave it: centred. */
@Composable
private fun StartProgress(screen: StartScreen, failed: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.widthIn(max = 560.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        screen.fraction?.let { StartBar(it, Modifier.widthIn(max = 400.dp).fillMaxWidth()) }
        Text(
            screen.label,
            color = if (failed) Sov.Red300 else Sov.Slate100,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (screen.detail.isNotEmpty()) {
            Text(
                screen.detail,
                color = Sov.Slate300,
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
            )
        }
        // How to leave a start that is slow, stuck or failed: B goes to the game.
        Text(
            GameStart.MENU_HINT,
            color = Sov.Slate400,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The loading screen's scrim: black at 55%, deepening over the top and bottom 40% to 80% at the
 * edges (55% under another 55% fading out across each band: 1 - 0.45 × 0.45).
 */
private val SCRIM_SHADE = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.7975f),
    0.4f to Color.Black.copy(alpha = 0.55f),
    0.6f to Color.Black.copy(alpha = 0.55f),
    1f to Color.Black.copy(alpha = 0.7975f),
)

/**
 * The start's bar, gliding to each new [fraction] (polled four times a second), and never back
 * ([ForwardOnly], its one owner, over the whole start): a phase that reports less than the last
 * (a check of the connection that starts again, the pair changed) holds it where it is.
 */
@Composable
private fun StartBar(fraction: Double, modifier: Modifier = Modifier) {
    val forward = remember { ForwardOnly() }
    var furthest by remember { mutableFloatStateOf(fraction.toFloat()) }
    LaunchedEffect(fraction) { furthest = forward.next(fraction).toFloat() }
    val shown by animateFloatAsState(furthest, tween(250), label = "start")
    LinearProgressIndicator(
        progress = { shown },
        modifier = modifier.height(6.dp).clip(RoundedCornerShape(3.dp)),
        color = Sov.Accent,
        trackColor = Color.White.copy(alpha = 0.15f),
        drawStopIndicator = {},
    )
}
