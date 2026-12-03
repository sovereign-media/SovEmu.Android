package media.sovereign.sovemu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import media.sovereign.sovemu.ui.ControllerSettings
import media.sovereign.sovemu.ui.ControllerSettingsViewModel
import media.sovereign.sovemu.ui.DisplayFiltersSettings
import media.sovereign.sovemu.ui.DisplayFiltersViewModel
import media.sovereign.sovemu.ui.PlayerScreen
import media.sovereign.sovemu.ui.PlayerViewModel
import media.sovereign.sovemu.ui.Sov
import media.sovereign.sovemu.ui.controllerSystems

/**
 * The screens every surface draws alike, until each surface has its own (`TvSurface`,
 * `MobileSurface`): the player, the Account screen's controller settings (the in-game menu's
 * component, outside a game) and its display filters.
 */
fun EntryProviderScope<Route>.sharedRoutes(app: AppRoutes) = with(app) {
    with(shell) {
        entry<Route.Play>({ it.key }) { r ->
            val touchControls by presence.touchControls
                .collectAsStateWithLifecycle(presence.touchControlsNow)
            val controllerNeeded by presence.controllerNeeded
                .collectAsStateWithLifecycle(presence.controllerNeededNow)
            val player = hiltViewModel<
                PlayerViewModel,
                PlayerViewModel.Factory,
                >(creationCallback = { it.create(r.game, r.system, r.start) })
            PlayerScreen(
                player,
                r.system,
                systems,
                r.game,
                r.start,
                controller,
                touchControls,
                controllerNeeded = controllerNeeded,
                stats = statsOn,
                onStatsChange = {
                    statsOn = it
                    settings.stats = it
                },
                onExit = {
                    gamePaused = false
                    controller.clear()
                    pop()
                },
                onPaused = { gamePaused = it },
            )
        }
        entry<Route.Controllers>({ it.key }) {
            val model = hiltViewModel<ControllerSettingsViewModel>()
            val state by model.controllerSettings.state.collectAsStateWithLifecycle()
            val offered =
                remember(systems, state.system) { controllerSystems(systems, state.system) }
            // The systems arrive with the library: the first chosen once they have.
            LaunchedEffect(offered) { model.open(offered.map { it.id }) }
            Box(
                Modifier.fillMaxSize().background(Sov.Surface).safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                ControllerSettings(
                    controller,
                    model.controllerSettings,
                    offered,
                    onClose = pop,
                    onSystem = model::chose,
                )
            }
        }
        entry<Route.DisplayFilters>({ it.key }) {
            val model = hiltViewModel<DisplayFiltersViewModel>().displayFilters
            val filters by model.filters.collectAsStateWithLifecycle()
            val loaded by model.loaded.collectAsStateWithLifecycle()
            val message by model.message.collectAsStateWithLifecycle()
            Box(
                Modifier.fillMaxSize().background(Sov.Surface).safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                DisplayFiltersSettings(
                    systems,
                    filters,
                    loaded,
                    message,
                    onChange = model::set,
                    onClose = pop,
                )
            }
        }
    }
}
