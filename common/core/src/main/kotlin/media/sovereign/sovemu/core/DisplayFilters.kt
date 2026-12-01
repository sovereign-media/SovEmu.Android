package media.sovereign.sovemu.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// How the game's picture is drawn (SovEmu's docs/DISPLAY_FILTERS.md): one filter per user per
// system, kept on the server and drawn by the same shader on every client (`FilterDrawer`).

/**
 * The display filters, in the order and with the labels every client lists them. Each one's
 * [ordinal] is its number in the shader (`#define FILTER n`, after display-filters.glsl's own
 * `#define`s), so the order is part of the contract.
 */
enum class DisplayFilter(val label: String) {
    SHARP("Sharp pixels"),
    SMOOTH("Smooth"),
    SCANLINES("Scanlines"),
    CRT("CRT"),
    LCD("Handheld LCD"),
    COMPOSITE("Composite"),
    ;

    companion object {
        /** The default: a system without a choice is drawn this way. */
        val DEFAULT = SHARP

        /** The filter the server calls [name]; one this app does not know is [DEFAULT]. */
        fun of(name: String): DisplayFilter = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** The display filter calls [DisplayFiltersModel] needs (`SovEmuApi`, or a fake in tests). */
interface DisplayFilterService {
    /** This user's choices, by system id: a system missing is drawn [DisplayFilter.DEFAULT]. */
    suspend fun displayFilters(): Map<String, DisplayFilter>

    /** Chooses [filter] for [system]; returns what the server now has for it. */
    suspend fun setDisplayFilter(system: String, filter: DisplayFilter): DisplayFilter
}

/**
 * This user's display filter for each system, as the in-game menu and the Account screen's
 * *Display filters* show and change them. [filters] holds the choices (a system missing is
 * [DisplayFilter.DEFAULT]: [filterFor]); [loaded] says the server has answered. A choice shows at
 * once and stays shown if the server cannot save it: [message] says so (null once something
 * works), since snapping the picture back would only confuse. Work runs in [scope].
 */
class DisplayFiltersModel(
    private val service: DisplayFilterService,
    private val scope: CoroutineScope,
) {
    private val _filters = MutableStateFlow<Map<String, DisplayFilter>>(emptyMap())
    val filters: StateFlow<Map<String, DisplayFilter>> = _filters.asStateFlow()
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Reads the choices from the server; a choice made meanwhile is kept over what it says. */
    fun load() {
        scope.launch {
            attempt { service.displayFilters() }
                .onSuccess { read ->
                    _filters.update { mine -> read + mine }
                    _message.value = null
                }
                .onFailure { e -> _message.value = "Could not load display filters: ${e.message}" }
            _loaded.value = true
        }
    }

    fun filterFor(system: String): DisplayFilter = _filters.value[system] ?: DisplayFilter.DEFAULT

    /** Chooses [filter] for [system]: shown at once, then saved. */
    fun set(system: String, filter: DisplayFilter) {
        _filters.update { it + (system to filter) }
        scope.launch {
            attempt { service.setDisplayFilter(system, filter) }
                .onSuccess { saved ->
                    _filters.update { it + (system to saved) }
                    _message.value = null
                }
                .onFailure { e -> _message.value = "Display filter not saved: ${e.message}" }
        }
    }
}
