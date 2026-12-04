package media.sovereign.sovemu

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hands a copy of the next frame to whoever waits for it ([take]): the frame thread [offer]s
 * every frame, and a copy is made only while someone waits, so playing costs nothing. A copy
 * that arrives as the wait ends (timed out, or cancelled) is let go of, never left behind.
 */
internal class NextFrame<T : Any> {
    private val waiting = AtomicReference<CancellableContinuation<T?>?>(null)

    /**
     * The next frame's copy, waiting at most [timeoutMs]; null when none came in time or it
     * could not be copied.
     */
    suspend fun take(timeoutMs: Long): T? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { waiter ->
            waiting.set(waiter)
            waiter.invokeOnCancellation { waiting.compareAndSet(waiter, null) }
        }
    }

    /** A frame came: [copy] it for the one waiting, if anyone is; [release] it if they left. */
    fun offer(copy: () -> T?, release: (T) -> Unit) {
        val waiter = waiting.getAndSet(null) ?: return
        val value = copy()
        waiter.resume(value) { _, copied, _ -> copied?.let(release) }
    }
}
