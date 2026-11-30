package media.sovereign.sovemu.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import media.sovereign.sovemu.core.AUTO_SLOT
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.GamePatch
import media.sovereign.sovemu.core.SystemSummary

/**
 * A game's side panel away from its system's page (Home's hero *Details*): the panel with its
 * saves and patches from [panel], the collections drawer it opens, and a line when a change
 * fails. [game] null closes it; [system] is the game's.
 */
@Composable
fun GamePanelHost(
    game: Game?,
    system: SystemSummary?,
    panel: GamePanelData,
    onClose: () -> Unit,
    onPlay: (Game, Start) -> Unit,
    onFavourite: suspend (Game, Boolean) -> String?,
    onPatch: suspend (Game, GamePatch?) -> String?,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<String?>(null) }
    var collectionsOpen by remember { mutableStateOf(false) }
    // Counts the collections drawer's closings: each sends the focus back to the panel's button.
    var backToCollections by remember { mutableIntStateOf(0) }
    val slots by panel.saves.collectAsStateWithLifecycle()
    val patches by panel.patches.collectAsStateWithLifecycle()
    // The panel slides out after its game is gone: it keeps the system it last showed (not
    // state: it only ever follows [system]).
    val last = remember { arrayOfNulls<SystemSummary>(1) }
    if (system != null) last[0] = system
    val shown = system ?: last[0] ?: return

    LaunchedEffect(game?.id) {
        notice = null
        collectionsOpen = false
    }
    LaunchedEffect(game?.id, game?.patch) { panel.show(game?.id, game?.patch) }
    // The auto save comes with the game, so Continue never waits on the saves request.
    val auto = game?.autoSave != null || slots.any { it.slot == AUTO_SLOT }

    GamePanel(
        game, shown, slots, auto, onClose,
        onPlay = { start -> game?.let { onPlay(it, start) } },
        onFavourite = {
            game?.let { g ->
                scope.launch {
                    notice = onFavourite(g, !g.favourite)?.let {
                        "Could not change favourites: $it"
                    }
                }
            }
        },
        onCollections = { collectionsOpen = true },
        modifier = modifier,
        patches = patches,
        onPatch = { patch ->
            game?.let { g ->
                scope.launch {
                    notice = onPatch(g, patch)?.let { "Could not change the patch: $it" }
                }
            }
        },
        notice = notice,
        backToCollections = backToCollections,
        trapFocus = !collectionsOpen,
    )

    if (collectionsOpen && game != null) {
        // The drawer draws; its state and the calls behind it are the screen's.
        val collections = remember(game.id) { panel.collections(game.id) }
        LaunchedEffect(collections) { collections.load() }
        val choices by collections.choices.collectAsStateWithLifecycle()
        val error by collections.error.collectAsStateWithLifecycle()
        CollectionsDrawer(
            game,
            choices,
            error,
            collections::toggle,
            collections::create,
            onClose = {
                collectionsOpen = false
                backToCollections++
            },
        )
    }
}
