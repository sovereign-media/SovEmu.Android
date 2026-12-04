package media.sovereign.sovemu

import android.util.Log
import java.util.concurrent.Executors

/**
 * Where a game's native parts are let go of, in the order they are handed over and one at a
 * time: a stream's connection and channels ([Stream.close]), then the picture's renderer
 * ([StreamView.release]). Each blocks (a join, a disposal, a wait on the GL thread), and on a Fire
 * TV Stick doing them on the main thread held it up to a few hundred milliseconds just as Home
 * came back. One thread, so nothing is disposed twice or out of order.
 */
internal object Teardown {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "SovEmu.Teardown") }

    fun run(block: () -> Unit) {
        thread.execute {
            try {
                block()
            } catch (e: RuntimeException) {
                // A native part already gone: nothing left to let go of, and nothing to crash.
                Log.w("SovEmu.Teardown", "teardown failed", e)
            }
        }
    }
}
