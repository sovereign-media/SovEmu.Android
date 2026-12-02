package media.sovereign.sovemu

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import media.sovereign.sovemu.core.IceServer
import media.sovereign.sovemu.core.SessionInfo
import media.sovereign.sovemu.core.StartStatus
import media.sovereign.sovemu.core.startGame

/**
 * Game sessions on the server, owned by the app rather than the player screen: a start is
 * followed to the end even when the player has left (`docs/GAMEPLAY.md`, section 2), so a
 * session still starting then is stopped as soon as it exists, instead of running on until the
 * server's idle timeout. Stopping asks the worker to write its saves first.
 */
class Sessions(private val api: SovEmuApi, private val scope: CoroutineScope) {
    /**
     * Starts [gameId] now, named [startId], and follows it until it is ready ([startGame]):
     * each status the server gives goes to [onProgress], and the game's ICE servers, as soon as
     * the server has answered, to [onIceServers]. The player awaits the session.
     */
    fun start(
        gameId: Int,
        startId: String,
        slot: Int? = null,
        onIceServers: (List<IceServer>) -> Unit = {},
        onProgress: (StartStatus) -> Unit = {},
    ): Deferred<SessionInfo> = scope.async {
        startGame(api, gameId, startId, slot, onProgress, onIceServers)
    }

    /** Stops [session] once it has started (if it does), then runs [after]. */
    fun stop(session: Deferred<SessionInfo>, after: () -> Unit) {
        scope.launch {
            attempt { session.await() }.getOrNull()?.let { attempt { api.stopSession(it.id) } }
            after()
        }
    }
}
