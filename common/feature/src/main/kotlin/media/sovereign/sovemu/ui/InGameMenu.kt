package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.AUTO_SLOT
import media.sovereign.sovemu.core.DisplayFilter
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.SAVE_SLOTS
import media.sovereign.sovemu.core.SaveSlot
import media.sovereign.sovemu.core.SlotRow
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.formatAgo
import media.sovereign.sovemu.core.shotAspect
import media.sovereign.sovemu.core.slotRows

// The in-game menu: its pages (resume, saves, cheats, discs, display filter), opened over the
// paused game in the loading screen's overlay.

private enum class MenuPage { Main, Save, Load, Cheats, Disc, Filter }

/**
 * The in-game menu, as the web client's: a panel over the paused game, in the loading screen's
 * [GameOverlay] with the game's own frame behind (its [status] and [network] as the loading
 * screen shows them), the panel centred where the loading screen's bar is. The focus starts on
 * Resume and cannot leave the panel; Back (B on a controller) resumes. Save and Load open a
 * picker of the game's slots in the same panel, each with its screenshot and age; Back there
 * returns to the menu.
 */
@Composable
internal fun InGameMenu(
    game: Game,
    system: SystemSummary,
    onResume: () -> Unit,
    saves: suspend () -> List<SaveSlot>,
    cheats: @Composable (first: Modifier) -> Unit,
    /** A multi-disc game's disc count and the disc in the tray (1-based); 1 of 1 for most. */
    discs: Int,
    disc: Int,
    onDisc: (Int) -> Unit,
    onSaveTo: (Int) -> Unit,
    onLoadFrom: (Int) -> Unit,
    onControllers: () -> Unit,
    /** How the game's system is drawn, and the choice of another (for the system, not the game). */
    displayFilter: DisplayFilter,
    onDisplayFilter: (DisplayFilter) -> Unit,
    /** The paused game drawn with a filter not chosen yet, beside the filters. */
    filterPreview: @Composable (DisplayFilter, Modifier) -> Unit,
    stats: Boolean,
    onStatsChange: (Boolean) -> Unit,
    onQuit: () -> Unit,
    status: String?,
    network: String?,
    modifier: Modifier = Modifier,
) {
    var page by remember { mutableStateOf(MenuPage.Main) }
    // The page the main page was come back to from, whose row then takes the focus (not Resume).
    var cameFrom by remember { mutableStateOf<MenuPage?>(null) }
    fun back() {
        cameFrom = page
        page = MenuPage.Main
    }
    var slots by remember { mutableStateOf<List<SaveSlot>?>(null) }
    LaunchedEffect(page) {
        if (page == MenuPage.Save || page == MenuPage.Load) {
            slots = null
            slots = saves()
        }
    }
    BackHandler(enabled = page != MenuPage.Main) { back() }

    val first = remember { FocusRequester() }
    LaunchedEffect(page, slots == null) {
        repeat(10) {
            withFrameNanos { }
            if (first.requestFocus()) return@LaunchedEffect
        }
    }
    GameOverlay(game, system, status, network, modifier) {
        MenuPanel(
            page,
            when (page) {
                MenuPage.Main -> 360.dp
                MenuPage.Filter -> 720.dp
                else -> 480.dp
            },
            Modifier.align(Alignment.Center),
        ) {
            // The game's badge and title are the overlay's, bottom left: a page names itself.
            val heading = when (page) {
                MenuPage.Main -> null
                MenuPage.Save -> "Save to a slot"
                MenuPage.Load -> "Load a save"
                MenuPage.Cheats -> "Cheats"
                MenuPage.Disc -> "Change disc"
                MenuPage.Filter -> "Display filter"
            }
            heading?.let {
                Text(
                    it,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(8.dp),
                )
            }
            when (page) {
                MenuPage.Main -> {
                    val backFromFilter = cameFrom == MenuPage.Filter
                    MenuItem(
                        "Resume",
                        Lucide.Play,
                        if (backFromFilter) Modifier else Modifier.focusRequester(first),
                        onClick = onResume,
                    )
                    MenuItem("Save state", Lucide.Check, onClick = { page = MenuPage.Save })
                    MenuItem("Load state", Lucide.History, onClick = { page = MenuPage.Load })
                    if (discs > 1) {
                        MenuItem(
                            "Change disc · disc $disc of $discs",
                            Lucide.Disc3,
                            onClick = { page = MenuPage.Disc },
                        )
                    }
                    MenuItem("Cheats", Lucide.Sparkles, onClick = { page = MenuPage.Cheats })
                    MenuItem("Controllers", Lucide.Gamepad2, onClick = onControllers)
                    MenuItem(
                        "Display filter",
                        Lucide.Monitor,
                        if (backFromFilter) Modifier.focusRequester(first) else Modifier,
                        detail = displayFilter.label,
                        onClick = { page = MenuPage.Filter },
                    )
                    MenuItem(
                        if (stats) "Hide stats" else "Show stats",
                        Lucide.Activity,
                        detail = STATS_WARNING,
                        onClick = { onStatsChange(!stats) },
                    )
                    Box(
                        Modifier
                            .padding(vertical = 4.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Sov.Hairline),
                    )
                    MenuItem("Quit game", Lucide.LogOut, onClick = onQuit)
                }

                MenuPage.Cheats -> cheats(Modifier.focusRequester(first))

                MenuPage.Filter -> {
                    // The filter under the focus, drawn beside the list before it is chosen.
                    var previewing by remember { mutableStateOf(displayFilter) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(
                            Modifier.width(260.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            DisplayFilterChoices(
                                displayFilter,
                                Modifier.focusRequester(first),
                                onFocus = { previewing = it },
                                // Applied, and back to the menu: never straight back into the game.
                                onPick = {
                                    onDisplayFilter(it)
                                    back()
                                },
                            )
                        }
                        filterPreview(previewing, Modifier.weight(1f).aspectRatio(4f / 3f))
                    }
                }

                MenuPage.Disc -> for (n in 1..discs) {
                    MenuItem(
                        if (n == disc) "Disc $n · in the console" else "Disc $n",
                        Lucide.Disc3,
                        if (n == disc) Modifier.focusRequester(first) else Modifier,
                    ) { onDisc(n) }
                }

                else -> {
                    val list = slots
                    if (list == null) {
                        Text(
                            "Loading saves…",
                            color = Sov.Slate400,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    } else {
                        val saving = page == MenuPage.Save
                        val rows = slotRows(
                            list,
                            if (saving) SAVE_SLOTS else listOf(AUTO_SLOT) + SAVE_SLOTS,
                            emptyEnabled = saving,
                        )
                        val firstEnabled = rows.indexOfFirst { it.enabled }
                        rows.forEachIndexed { i, row ->
                            SlotItem(
                                row,
                                if (i == firstEnabled) Modifier.focusRequester(first) else Modifier,
                            ) { if (saving) onSaveTo(row.slot) else onLoadFrom(row.slot) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The menu's panel, [width] wide: its pages stacked, holding the focus. A short screen (a phone
 * held sideways) scrolls it, only as far as the focus needs, from the top of each [page].
 */
@Composable
private fun MenuPanel(
    page: MenuPage,
    width: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) }
    ScrollsMinimally {
        Column(
            modifier
                .width(width)
                .clip(RoundedCornerShape(16.dp))
                .background(Sov.Panel)
                .border(1.dp, Sov.Edge, RoundedCornerShape(16.dp))
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .verticalScroll(scroll)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

/**
 * A save slot in a picker: its screenshot (or a blank), name and age; dimmed when it cannot be
 * picked.
 */
@Composable
private fun SlotItem(row: SlotRow, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val now = remember { System.currentTimeMillis() / 1000 }
    Row(
        modifier
            .fillMaxWidth()
            .height(72.dp)
            .graphicsLayer { alpha = if (row.enabled) 1f else 0.4f }
            .focusHalo({ focused }, 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Sov.FocusFill else Color.Transparent)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = row.enabled,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .height(56.dp)
                // The shot's own shape, as the player shows the game.
                .aspectRatio(shotAspect(row.save?.screenshotAspect))
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black)
                .border(1.dp, Sov.Hairline, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            row.save?.let { save ->
                save.screenshotUrl?.let {
                    Screenshot(it, save.screenshotAspect, Modifier.fillMaxSize())
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(row.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                row.save?.let { "Saved " + formatAgo(it.savedAt.toLong(), now) } ?: "Empty",
                color = Sov.Slate400,
                fontSize = 13.sp,
            )
        }
    }
}

/**
 * A row of the in-game menu (and of *Display filters*): focusable, with a fill when focused. No
 * [icon] leaves its space, so a list of choices lines up with one marked.
 */
@Composable
internal fun MenuItem(
    label: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    /** A second, smaller line under the label (a trade-off worth knowing before choosing it). */
    detail: String? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .focusHalo({ focused }, 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Sov.FocusFill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            LucideIcon(icon, tint = if (focused) Color.White else Sov.Slate400, size = 20.dp)
        } else {
            Box(Modifier.size(18.dp))
        }
        Column(Modifier.padding(vertical = if (detail != null) 6.dp else 0.dp)) {
            Text(label, color = Color.White, fontSize = 16.sp)
            if (detail != null) Text(detail, color = Sov.Slate400, style = SovType.RowHint)
        }
    }
}
