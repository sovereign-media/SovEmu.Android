package media.sovereign.sovemu.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import media.sovereign.sovemu.ClientEvents
import media.sovereign.sovemu.Load
import media.sovereign.sovemu.Settings
import media.sovereign.sovemu.SovEmuApi
import media.sovereign.sovemu.Store
import media.sovereign.sovemu.core.AccountFacts
import media.sovereign.sovemu.core.AccountText
import media.sovereign.sovemu.core.ClientInfo
import media.sovereign.sovemu.core.ProfileFacts
import media.sovereign.sovemu.core.User
import media.sovereign.sovemu.core.attempt

/** The Account screen's tabs, in order. */
enum class AccountTab(val label: String) {
    Profile(AccountText.PROFILE),
    Settings(AccountText.SETTINGS),
}

/**
 * The Account screen, as Sovereign.Android's `AccountViewModel`: the `Account` query's facts,
 * written out for both surfaces ([profile]), and the server's uptime, which ticks on its own
 * flow ([uptime]). The settings (music, the screensaver) are the app's own, kept by the shell
 * that plays the music and runs the screensaver, and reach the screen through its `Nav`.
 */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val api: SovEmuApi,
    store: Store,
    settings: Settings,
    clientInfo: ClientInfo,
) : ViewModel() {
    private val facts = MutableStateFlow<Load<AccountFacts>>(Load.Loading)

    /** Asks the server for the facts (once per visit: the screen's ViewModel goes with it). */
    private fun load() {
        viewModelScope.launch {
            facts.value = attempt { api.account() }.fold(
                { Load.Ready(it) },
                { Load.Failed(it.message ?: "") },
            )
        }
    }

    private val appVersion = clientInfo.build
    private val zone: ZoneId = ZoneId.systemDefault()

    val profile: StateFlow<ProfileFacts> = combine(facts, store.user, settings.server) { f, u, s ->
        profileOf(f, u, s)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        profileOf(facts.value, store.user.value, settings.server.value),
    )

    private fun profileOf(f: Load<AccountFacts>, user: User?, server: String) = ProfileFacts.of(
        facts = (f as? Load.Ready)?.value,
        failed = f is Load.Failed,
        user = user?.username,
        admin = user?.isAdmin,
        device = ClientEvents.device,
        appVersion = appVersion,
        server = server,
        zone = zone,
    )

    /** The server's uptime, written again each half minute while the screen shows it. */
    val uptime: StateFlow<String> = combine(facts, ticks()) { f, now ->
        ProfileFacts.uptime((f as? Load.Ready)?.value, f is Load.Failed, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountText.LOADING)

    init {
        load()
    }

    private fun ticks() = flow {
        while (true) {
            emit(Instant.now())
            delay(30_000)
        }
    }
}
