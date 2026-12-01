package media.sovereign.sovemu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import media.sovereign.sovemu.core.DisplayFilter
import media.sovereign.sovemu.core.SystemSummary

// The display filters (SovEmu's docs/DISPLAY_FILTERS.md), as the in-game menu's *Display filter*
// and the Account screen's *Display filters* choose them: one per system, saved on the server.

/**
 * The six filters, in the spec's order, as rows of the menu around them: [current] is marked,
 * and gets [first] (its focus requester).
 */
@Composable
internal fun DisplayFilterChoices(
    current: DisplayFilter,
    first: Modifier,
    /** The filter whose row has the focus, as it moves (for a preview). */
    onFocus: (DisplayFilter) -> Unit = {},
    onPick: (DisplayFilter) -> Unit,
) {
    for (f in DisplayFilter.entries) {
        MenuItem(
            f.label,
            if (f == current) Lucide.Check else null,
            (if (f == current) first else Modifier).onFocusChanged { if (it.isFocused) onFocus(f) },
        ) { onPick(f) }
    }
}

/**
 * The systems [DisplayFiltersSettings] lists: those with games, and any that has a choice of its
 * own (its games may come back).
 */
fun displayFilterSystems(
    systems: List<SystemSummary>,
    filters: Map<String, DisplayFilter>,
): List<SystemSummary> =
    systems.filter { it.gameCount > 0 || (filters[it.id] ?: DisplayFilter.DEFAULT).isChosen() }

private fun DisplayFilter.isChosen() = this != DisplayFilter.DEFAULT

/**
 * *Display filters*, from the Account screen: every system with its filter; choosing one opens the
 * six, the current marked, and a pick saves it for that system and comes back to the list, on
 * that system. Works with a controller: D-pad to move, A to pick, B (Back) to go back.
 */
@Composable
fun DisplayFiltersSettings(
    systems: List<SystemSummary>,
    filters: Map<String, DisplayFilter>,
    loaded: Boolean,
    message: String?,
    onChange: (system: String, filter: DisplayFilter) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    /** The system whose six are open; null for the list. */
    var open by rememberSaveable { mutableStateOf<String?>(null) }

    /** The system last opened, focused when the list comes back. */
    var last by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler { if (open != null) open = null else onClose() }
    val shown = remember(systems, filters) { displayFilterSystems(systems, filters) }
    val first = remember { FocusRequester() }
    // The focus goes in once there is something to focus: the list waits for the systems.
    LaunchedEffect(open, shown.isEmpty()) {
        repeat(10) {
            withFrameNanos { }
            if (first.requestFocus()) return@LaunchedEffect
        }
    }
    Column(
        modifier
            .width(560.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Sov.Panel)
            .border(1.dp, Sov.Edge, RoundedCornerShape(16.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val system = shown.firstOrNull { it.id == open }
        Text(
            system?.name ?: "Display filters",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
        )
        Text(
            if (system != null) {
                "How its games are drawn, on every TV, phone or browser you sign in to."
            } else {
                "How each system's games are drawn, on every TV, phone or browser you sign in to."
            },
            color = Sov.Slate400,
            fontSize = 14.sp,
            modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
        )
        if (system != null) {
            DisplayFilterChoices(
                filters[system.id] ?: DisplayFilter.DEFAULT,
                Modifier.focusRequester(first),
            ) {
                onChange(system.id, it)
                open = null
            }
        } else if (shown.isEmpty()) {
            Text(
                if (loaded) "No games yet." else "Loading…",
                color = Sov.Slate400,
                fontSize = 14.sp,
                modifier = Modifier.padding(12.dp),
            )
        } else {
            val focusOn = shown.firstOrNull { it.id == last } ?: shown.first()
            // A long list scrolls, as the focus moves down it.
            Box(Modifier.heightIn(max = 440.dp)) {
                ScrollsMinimally {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        for (s in shown) {
                            MenuItem(
                                s.name,
                                null,
                                if (s == focusOn) Modifier.focusRequester(first) else Modifier,
                                detail = (filters[s.id] ?: DisplayFilter.DEFAULT).label,
                            ) {
                                last = s.id
                                open = s.id
                            }
                        }
                    }
                }
            }
        }
        message?.let {
            Text(
                it,
                color = Sov.Amber200,
                fontSize = 14.sp,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
