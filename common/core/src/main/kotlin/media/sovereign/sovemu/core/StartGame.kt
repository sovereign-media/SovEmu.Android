package media.sovereign.sovemu.core

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import media.sovereign.sovemu.core.graphql.type.StartPhase

/** What [startGame] asks the server; `SovEmuApi` implements it. */
interface StartService {
    /** `beginSession`: starts the game and answers at once with its first status. */
    suspend fun beginSession(gameId: Int, startId: String, slot: Int?): StartStatus

    /** `startProgress`: how far the start has got. */
    suspend fun startProgress(startId: String): StartStatus
}

/** How [startGame] follows a start (`docs/GAMEPLAY.md`, section 2). */
object StartGameDefaults {
    /** Between two looks at the start's progress. */
    const val POLL_MS = 250L

    /**
     * Looks that go unanswered (the server cannot be reached) this long in a row end the start:
     * the server forgets a start a minute after it finishes, so it could not be followed anyway.
     */
    const val UNANSWERED_MS = 60_000L
}

/** The server could not start the game: [message] is its reason. */
class StartFailed(message: String) : Exception(message)

/**
 * Starts [gameId] as [startId] (from [slot], when given) and follows it until it is ready:
 * `beginSession`, then `startProgress` every [pollMs], each status told to [onProgress], until
 * `READY` (its session is returned) or `FAILED` (thrown as [StartFailed]). A look that fails
 * keeps the last word; a server that does not answer for [unansweredMs] ends it. A `beginSession`
 * whose answer was lost may still have started the game, so it is followed all the same, and its
 * error thrown only if the server does not know the start. Following a start to the end even
 * when the player has left lets the caller stop it as soon as it exists (`stopSession`) rather
 * than leave it to the server's idle timeout.
 */
suspend fun startGame(
    api: StartService,
    gameId: Int,
    startId: String,
    slot: Int? = null,
    onProgress: (StartStatus) -> Unit = {},
    pollMs: Long = StartGameDefaults.POLL_MS,
    unansweredMs: Long = StartGameDefaults.UNANSWERED_MS,
): SessionInfo {
    var lost: Exception? = null
    var status: StartStatus? = try {
        api.beginSession(gameId, startId, slot)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        // The server answered, and refused.
        throw e
    } catch (e: Exception) {
        lost = e
        null
    }
    var unanswered = 0L
    while (true) {
        status?.let { s ->
            onProgress(s)
            when (s.phase) {
                StartPhase.READY ->
                    // Ready, but no longer this user's game: another start replaced it.
                    return s.session ?: throw StartFailed("another game started in its place")

                StartPhase.FAILED -> throw StartFailed(s.error ?: "the server gave no reason")

                else -> {}
            }
        }
        delay(pollMs)
        status = try {
            api.startProgress(startId).also { unanswered = 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // Not known (a `beginSession` that never arrived), or refused.
            throw lost ?: e
        } catch (e: Exception) {
            unanswered += pollMs
            if (unanswered >= unansweredMs) throw e
            null
        }
    }
}
