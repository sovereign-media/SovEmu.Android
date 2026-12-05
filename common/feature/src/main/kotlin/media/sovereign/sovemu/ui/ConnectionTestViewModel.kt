package media.sovereign.sovemu.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import media.sovereign.sovemu.SovEmuApi
import media.sovereign.sovemu.core.ConnectionResult
import media.sovereign.sovemu.core.TestProgress
import media.sovereign.sovemu.core.attempt
import media.sovereign.sovemu.runConnectionTest

/** A connection test screen's state: a run under way and how it is getting on, or the last result. */
data class ConnectionTestState(
    val running: Boolean = false,
    val progress: TestProgress? = null,
    val result: ConnectionResult? = null,
)

/**
 * The connection test screen (SovEmu#395), on both surfaces: one run at a time. Leaving the
 * screen clears this, which cancels a run and closes its connection, so a partial result is
 * never shown.
 */
@HiltViewModel
class ConnectionTestViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: SovEmuApi,
) : ViewModel() {
    private val _state = MutableStateFlow(ConnectionTestState())
    val state: StateFlow<ConnectionTestState> = _state.asStateFlow()

    private var run: Job? = null

    fun run() {
        if (run?.isActive == true) return
        _state.update { it.copy(running = true, progress = TestProgress(false, null)) }
        run = viewModelScope.launch {
            val result = attempt {
                runConnectionTest(
                    context,
                    api.connectionTestServers(),
                    answer = api::testConnection,
                    onProgress = { p -> _state.update { it.copy(progress = p) } },
                )
            }.getOrElse { ConnectionResult.Failed(it.message ?: it.toString()) }
            _state.value = ConnectionTestState(result = result)
        }
    }
}
