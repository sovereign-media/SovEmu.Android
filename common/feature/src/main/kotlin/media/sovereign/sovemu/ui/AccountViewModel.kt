package media.sovereign.sovemu.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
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
 * written out for both surfaces ([profile]), and the server's uptime ([uptime]). The settings (music) are the app's own, kept by the shell that plays the
 * music, and reach the screen through its `Nav`.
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

    /**
     * The server's uptime as of opening the screen: it is not kept up to date while the screen is
     * shown (to the minute, it needs no ticking).
     */
    val uptime: StateFlow<String> = facts.map { f ->
        ProfileFacts.uptime((f as? Load.Ready)?.value, f is Load.Failed, Instant.now())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AccountText.LOADING)

    init {
        load()
    }
}
