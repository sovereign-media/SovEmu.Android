package media.sovereign.sovemu

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import media.sovereign.sovemu.core.AuthState
import media.sovereign.sovemu.core.DeepLink
import media.sovereign.sovemu.core.Game
import media.sovereign.sovemu.core.LinkPlan
import media.sovereign.sovemu.core.LinkStart
import media.sovereign.sovemu.core.LinkStep
import media.sovereign.sovemu.core.MenuTrack
import media.sovereign.sovemu.core.MusicVolume
import media.sovereign.sovemu.core.SystemSummary
import media.sovereign.sovemu.core.User
import media.sovereign.sovemu.core.attempt
import media.sovereign.sovemu.ui.LaunchPage
import media.sovereign.sovemu.ui.LocalBackground
import media.sovereign.sovemu.ui.LocalScreenQuestion
import media.sovereign.sovemu.ui.Nav
import media.sovereign.sovemu.ui.NoControllerConfirm
import media.sovereign.sovemu.ui.NowPlayingToast
import media.sovereign.sovemu.ui.QuitConfirm
import media.sovereign.sovemu.ui.QuitOnRootBack
import media.sovereign.sovemu.ui.Start
import media.sovereign.sovemu.ui.rememberViewModelStoreOwner
import media.sovereign.sovemu.ui.scanlines

/** A place in the app. [key] names its saved state (scroll position, filters, focus). */
sealed interface Route {
    val key: String

    data object Home : Route {
        override val key = "home"
    }

    /** Search; [query] the text it starts with (a deep link's). */
    data class Search(val query: String = "") : Route {
        override val key = if (query.isEmpty()) "search" else "search:$query"
    }

    data class System(val system: SystemSummary, val open: Int? = null) : Route {
        override val key = "system:${system.id}"
    }

    data class Play(val system: SystemSummary, val game: Game, val start: Start) : Route {
        override val key = "play:${game.id}"
    }

    /** The Account screen (*Profile*, *Settings*), from the avatar's entry in the navigation. */
    data object Account : Route {
        override val key = "account"
    }

    /** *Sign in a TV*, from the Account screen on a phone or tablet. */
    data object SignInTv : Route {
        override val key = "sign-in-tv"
    }

    /**
     * *Controllers*, from the Account screen: the controller settings outside a game, the same
     * component as the in-game menu's, on the system last chosen.
     */
    data object Controllers : Route {
        override val key = "controllers"
    }

    /** *Display filters*, from the Account screen: how each system's games are drawn. */
    data object DisplayFilters : Route {
        override val key = "display-filters"
    }

    /** *Change user or server*, from the Account screen: *Who's watching?* over the app. */
    data object Accounts : Route {
        override val key = "accounts"
    }

    /** *Connection test*, from the Account screen: a game's connection without the game. */
    data object ConnectionTest : Route {
        override val key = "connection-test"
    }
}

/** The player's [Start] for a link's. */
private fun LinkStart.toStart(): Start = when (this) {
    LinkStart.Ask -> Start.Ask
    LinkStart.Continue -> Start.Continue
    LinkStart.New -> Start.New
    is LinkStart.Slot -> Start.FromSlot(slot)
}

/** A track that started, for the toast: [key] new for each start, so the same track twice shows twice. */
data class NowPlaying(val key: Int, val track: MenuTrack)

/**
 * Whether the app keeps the screen on: only while a game is being played (not paused), where the
 * player may watch without pressing anything. Everywhere else the device's own screensaver and
 * sleep run on their own timers, as Amazon's Fire TV certification checks; they also stop a TV
 * switched off (a sound bar keeping the HDMI link up) from playing the menu music for ever.
 */
fun keepsScreenOn(inGame: Boolean, gamePaused: Boolean): Boolean = inGame && !gamePaused

/**
 * What the shared app holds of the activity: the singletons, the window's controllers and music,
 * and the app-wide settings the Account screen switches. The activity makes one and
 * reads back whether a game is playing ([playing]) for its input routing.
 */
class Shell(
    val settings: Settings,
    val api: SovEmuApi,
    val store: Store,
    val controller: Controller,
    val presence: InputPresence,
    /** Work that outlives a screen (a sign-out's revoke): the activity's. */
    val scope: CoroutineScope,
    /** The menus' music should start or stop ([menusWantMusic] changed). */
    private val onMusic: () -> Unit,
    /** Keep the screen on (false: the device's own screensaver and sleep timers take over). */
    val keepScreenOn: (Boolean) -> Unit,
    /** Leave the app (Back on Home, confirmed). */
    val quit: () -> Unit,
    /** Tells the player something briefly, over whatever is on screen (a link that failed). */
    val say: (String) -> Unit = {},
    /** Whether music plays before the player chooses: the TV apps'. */
    musicByDefault: Boolean = false,
    /** The music's volume changed: heard at once. */
    private val onMusicVolume: (Float) -> Unit = {},
) {
    /**
     * A deep link waiting to be opened: by the signed-in app, once someone is signed in on its
     * server, the library's systems have loaded and no game is being played.
     */
    var pendingLink by mutableStateOf<DeepLink?>(null)

    /** The menus' music. */
    var musicOn by mutableStateOf(settings.music(musicByDefault))

    /** Its volume, 0 to 1. */
    var musicVolume by mutableStateOf(settings.musicVolume)
        private set

    fun changeMusicVolume(volume: Float) {
        musicVolume = MusicVolume.clamp(volume)
        settings.musicVolume = musicVolume
        onMusicVolume(musicVolume)
    }

    /** A game is paused (its menu is open): the screen need not stay on. */
    var gamePaused by mutableStateOf(false)

    /** True while a game is playing: controller input goes to the game, not the UI. */
    var playing = false
        private set

    /** The track that started last, for the now-playing toast; [NowPlaying.key] new each time. */
    var nowPlaying by mutableStateOf<NowPlaying?>(null)
        private set

    /** A track has started: the toast names it. */
    fun trackStarted(track: MenuTrack) {
        nowPlaying = NowPlaying((nowPlaying?.key ?: 0) + 1, track)
    }

    /** The screens want music (not in a game, switched on). */
    var menusWantMusic = false
        private set

    /** What is on screen now: a game ([playing]), and whether the menus' [music] should play. */
    fun showing(playing: Boolean, music: Boolean) {
        this.playing = playing
        menusWantMusic = music
        onMusic()
    }
}

/**
 * What one surface draws over the shared app, as Sovereign.Android's two UI stacks: the TV apps
 * (`:common:feature-tv`) and the phone and tablet app (`:common:feature-mobile`) each give their
 * own screens. The back stack, settings and quit question are shared.
 */
interface Surface {
    /**
     * Around the whole app: what the surface gives every screen, its [TextInput] above all (and
     * on a TV, the app's own keyboard along the bottom of the screen: Fire TV's covers all of it).
     */
    @Composable
    fun Host(content: @Composable () -> Unit)

    /** The screens while nobody is signed in: [start]'s pages (sign-in, *Who's watching?*). */
    @Composable
    fun SignedOut(shell: Shell, start: List<LaunchPage>)

    /** The signed-in app's screens, one Navigation 3 entry per [Route]. */
    fun EntryProviderScope<Route>.routes(app: AppRoutes)
}

/**
 * What a surface's screens get from the signed-in app. [user] and [systems] are read through
 * their `State`: Navigation 3 keeps an entry's content from when it was first shown, so a plain
 * value captured then would never change (Home stayed on "No games yet" once the systems came).
 */
class AppRoutes(
    val shell: Shell,
    val nav: Nav,
    user: State<User?>,
    systems: State<List<SystemSummary>>,
    /** Opens a route (going back to it when it is on the stack already). */
    val push: (Route) -> Unit,
    /** Back one route. */
    val pop: () -> Unit,
    stats: MutableState<Boolean>,
) {
    /** The stats overlay is on (a setting, kept across games). */
    var statsOn by stats

    /** Who is signed in, once the server has said. */
    val user by user

    /** The library's systems; empty until they have loaded. */
    val systems by systems
}

/**
 * The app over [shell], drawing [surface]'s screens: the sign-in screens while nobody is signed
 * in, else the signed-in app (its back stack, the Account screen's settings, scan lines and the
 * quit question), shared by every app.
 */
@Composable
fun SovEmuApp(shell: Shell, surface: Surface): Unit = with(shell) {
    // Signed in = an account is active. Signing out, or a refresh the server refuses
    // (invalid_grant), comes back here to the sign-in screen.
    val auth by api.session.state.collectAsStateWithLifecycle()
    val account = (auth as? AuthState.Authenticated)?.accountId
    // Each account's own library: whatever the last one loaded, or still has in flight, goes.
    LaunchedEffect(account) { store.showFor(account) }
    // The TV's game mode for the whole app, not per game: each switch blinks some TVs.
    TvGameMode()
    if (account == null) {
        SideEffect { showing(playing = false, music = musicOn) }
        // Who's watching, the sign-in form, or Choose a server: started again whenever the
        // session moves (a server change, a sign-in ending).
        key(auth) { surface.SignedOut(shell, LaunchPage.start(auth, api)) }
        return
    }

    // Each account its own app: its back stack, saved state and navigation, from Home.
    // Its ViewModels too, in a store that goes when the account does.
    key(account) {
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides rememberViewModelStoreOwner(),
        ) {
            SignedIn(shell, surface)
        }
    }
}

/** The app, signed in: Home and everything over it. */
@Composable
private fun SignedIn(shell: Shell, surface: Surface): Unit = with(shell) {
    // The back stack is ours (a list of routes); Navigation 3 shows its top, keeps each
    // entry's saved state (scroll, filters, focus) while it is on the stack, drops it when
    // popped, and routes system Back to [pop].
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
    fun show(route: Route) {
        // Going to a screen already on the stack goes back to it (dropping those above).
        val at = stack.indexOfFirst { it.key == route.key }
        if (at >= 0) stack.removeRange(at, stack.size)
        stack.add(route)
    }
    // A game chosen with nothing to play it with (a TV with only its remote): asked about first.
    var unplayable by remember { mutableStateOf<Route.Play?>(null) }
    fun push(route: Route) {
        if (route is Route.Play && presence.controllerNeededNow) {
            unplayable = route
        } else {
            show(route)
        }
    }
    // Back on the home screen asks first: one press too many would leave for the launcher.
    var confirmQuit by remember { mutableStateOf(false) }
    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    val stats = remember { mutableStateOf(settings.stats) }
    val nav = remember {
        Nav(
            home = { stack.removeRange(1, stack.size) },
            search = { push(Route.Search()) },
            system = { push(Route.System(it)) },
            music = { musicOn },
            toggleMusic = {
                musicOn = !musicOn
                settings.setMusic(musicOn)
            },
            musicVolume = { musicVolume },
            setMusicVolume = ::changeMusicVolume,
            signOut = {
                // The revoke is sent without waiting: this works with the server down.
                scope.launch { api.signOut() }
            },
            account = { push(Route.Account) },
            signInTv = { push(Route.SignInTv) },
            accounts = { push(Route.Accounts) },
            controllers = { push(Route.Controllers) },
            displayFilters = { push(Route.DisplayFilters) },
            connectionTest = { push(Route.ConnectionTest) },
        )
    }

    val user = store.user.collectAsStateWithLifecycle()
    val systemsLoad = store.systems.collectAsStateWithLifecycle()
    val systemsState = remember {
        derivedStateOf { (systemsLoad.value as? Load.Ready)?.value.orEmpty() }
    }
    val systems by systemsState
    val route = stack.last()
    val app = remember(shell) { AppRoutes(shell, nav, user, systemsState, ::push, ::pop, stats) }
    val inGame = route is Route.Play
    // Music in the menus; never over a game, which has its own sound.
    val musicPlays = musicOn && !inGame
    SideEffect {
        if (route is Route.Play) controller.analogSticks = route.system.needsGpu
        showing(playing = inGame, music = musicPlays)
    }
    // The screen stays on only while a game is played: anywhere else the device's own
    // screensaver and sleep take over when their timers say. Leaving the signed-in app (a
    // sign-out) lets the screen go.
    val screenOn = keepsScreenOn(inGame, gamePaused)
    DisposableEffect(screenOn) {
        keepScreenOn(screenOn)
        onDispose { keepScreenOn(false) }
    }
    // Scan lines over the menus; never over a game being shown, whose stream is the console's
    // own picture.
    // The screen keeps its own focus while the quit question is up, and gets it back after.
    val screenFocus = remember { FocusRequester() }
    var askedToQuit by remember { mutableStateOf(false) }
    LaunchedEffect(confirmQuit) {
        if (confirmQuit) {
            askedToQuit = true
        } else if (askedToQuit) {
            screenFocus.requestFocus()
        }
    }
    QuitOnRootBack(atRoot = stack.size == 1 && !confirmQuit) { confirmQuit = true }
    // A controller connected while the question is up: what the player was waiting for, so the
    // game starts. Cancelled, the focus goes back where it was (the panel's Play).
    val controllerNeeded by presence.controllerNeeded
        .collectAsStateWithLifecycle(presence.controllerNeededNow)
    var askedAboutController by remember { mutableStateOf(false) }
    LaunchedEffect(unplayable, controllerNeeded) {
        val game = unplayable
        when {
            game != null && !controllerNeeded -> {
                unplayable = null
                show(game)
            }

            game != null -> askedAboutController = true

            askedAboutController -> {
                askedAboutController = false
                screenFocus.requestFocus()
            }
        }
    }
    // A browser sign-in that came back after the app was ended (Add user, from the account
    // menu): its sign-in form opens again to take it.
    LaunchedEffect(Unit) {
        if (BrowserSignIn.redirect.value != null) push(Route.Accounts)
    }
    // A deep link opens over Home once the systems it names have loaded; never over a game being
    // played (it waits until the game is left), so a link that arrives mid-game loses nothing.
    val link = pendingLink
    LaunchedEffect(link, inGame, systems) {
        if (link == null || inGame || systems.isEmpty()) return@LaunchedEffect
        // Cleared only once the game has come: clearing it changes this effect's key, which
        // would cancel the request still on its way.
        val steps = attempt { LinkPlan.of(link.target, api::game) }
            .also { pendingLink = null }
            .getOrElse {
                say("That link's game could not be opened")
                return@LaunchedEffect
            }
        stack.removeRange(1, stack.size)
        for (step in steps) {
            when (step) {
                is LinkStep.Search -> push(Route.Search(step.query))

                is LinkStep.System -> {
                    val system = systems.firstOrNull { it.id == step.system }
                    if (system == null) {
                        say("This server has no system \"${step.system}\"")
                        return@LaunchedEffect
                    }
                    push(Route.System(system, step.gameId))
                }

                is LinkStep.Play -> {
                    val system = systems.firstOrNull { it.id == step.game.system }
                        ?: return@LaunchedEffect
                    push(Route.Play(system, step.game, step.start.toStart()))
                }
            }
        }
    }
    val background by store.background.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().scanlines(route !is Route.Play)) {
        Box(Modifier.fillMaxSize().focusRequester(screenFocus).focusRestorer().focusGroup()) {
            CompositionLocalProvider(
                LocalBackground provides background,
                LocalScreenQuestion provides (unplayable != null),
            ) {
                NavDisplay(
                    backStack = stack,
                    onBack = ::pop,
                    // Each screen its own saved state and ViewModels, gone when it is popped.
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    // No animation: a transition composes two screens at once, which a TV
                    // pays for.
                    transitionSpec = {
                        EnterTransition.None togetherWith ExitTransition.None
                    },
                    popTransitionSpec = {
                        EnterTransition.None togetherWith ExitTransition.None
                    },
                    predictivePopTransitionSpec = {
                        EnterTransition.None togetherWith ExitTransition.None
                    },
                    entryProvider = entryProvider {
                        with(surface) { routes(app) }
                    },
                )
            }
        }
        // The track that just started, named at the bottom left: only while the music plays.
        nowPlaying?.let { now ->
            if (musicPlays) {
                key(now.key) {
                    NowPlayingToast(
                        now.track,
                        Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
        if (confirmQuit) QuitConfirm(onStay = { confirmQuit = false }, onQuit = quit)
        unplayable?.let { game ->
            NoControllerConfirm(
                onCancel = { unplayable = null },
                onStart = {
                    unplayable = null
                    show(game)
                },
            )
        }
    }
}
