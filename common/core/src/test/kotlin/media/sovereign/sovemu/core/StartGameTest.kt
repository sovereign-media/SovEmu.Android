package media.sovereign.sovemu.core

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import media.sovereign.sovemu.core.graphql.type.StartPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** `beginSession`, then `startProgress` every 250 ms until the game is ready or has failed. */
@OptIn(ExperimentalCoroutinesApi::class)
class StartGameTest {
    /** Answers [begin] (thrown if an exception), then each of [polls] in turn (likewise). */
    private class FakeStarts(private val begin: Any, private val polls: List<Any>) : StartService {
        val begun = mutableListOf<Triple<Int, String, Int?>>()
        var polled = 0

        override suspend fun beginSession(gameId: Int, startId: String, slot: Int?): StartStatus {
            begun += Triple(gameId, startId, slot)
            return answer(begin)
        }

        override suspend fun startProgress(startId: String): StartStatus =
            answer(polls[minOf(polled++, polls.lastIndex)])

        private fun answer(a: Any): StartStatus = when (a) {
            is Exception -> throw a
            else -> a as StartStatus
        }
    }

    private fun status(phase: StartPhase, error: String? = null, session: SessionInfo? = null) =
        StartStatus(phase, error = error, session = session, iceServers = ICE)

    /** The ICE servers each start was given, as the connection is made ready with them. */
    private val given = mutableListOf<List<IceServer>>()

    private suspend fun start(api: FakeStarts, seen: MutableList<StartPhase> = mutableListOf()) =
        startGame(
            api,
            gameId = 7,
            startId = "start-id",
            slot = 0,
            onProgress = { seen += it.phase },
            onIceServers = { given += it },
        )

    @Test
    fun `begins, then polls every 250 ms until ready, and returns its session`() = runTest {
        val api = FakeStarts(
            status(StartPhase.LAUNCHING),
            listOf(
                status(StartPhase.CORE),
                status(StartPhase.CONTENT),
                status(StartPhase.READY, session = SESSION),
            ),
        )
        val seen = mutableListOf<StartPhase>()
        assertSame(SESSION, start(api, seen))
        assertEquals(listOf(Triple(7, "start-id", 0)), api.begun)
        assertEquals(
            listOf(StartPhase.LAUNCHING, StartPhase.CORE, StartPhase.CONTENT, StartPhase.READY),
            seen,
        )
        assertEquals(3 * StartGameDefaults.POLL_MS, currentTime)
        assertEquals("the first answer's ICE servers, once", listOf(ICE), given)
    }

    @Test
    fun `a start ready at once is not polled`() = runTest {
        val api = FakeStarts(status(StartPhase.READY, session = SESSION), emptyList())
        assertSame(SESSION, start(api))
        assertEquals(0, api.polled)
    }

    @Test
    fun `a failed start says the server's reason`() = runTest {
        val api = FakeStarts(
            status(StartPhase.LAUNCHING),
            listOf(status(StartPhase.FAILED, error = "no core for this system")),
        )
        val e = failure { start(api) }
        assertTrue(e is StartFailed)
        assertEquals("no core for this system", e.message)
    }

    @Test
    fun `a refused begin is not followed`() = runTest {
        val api = FakeStarts(ApiException("NOT_FOUND", "No such game"), emptyList())
        assertEquals("No such game", failure { start(api) }.message)
        assertEquals(0, api.polled)
    }

    @Test
    fun `a begin whose answer was lost is followed all the same`() = runTest {
        // The server may have started it: leaving it would run the game unplayed.
        val api = FakeStarts(
            IOException("timeout"),
            listOf(status(StartPhase.CONTENT), status(StartPhase.READY, session = SESSION)),
        )
        assertSame(SESSION, start(api))
        assertEquals("from the first look instead", listOf(ICE), given)
        // One the server never heard of fails with the begin's own error.
        val never = FakeStarts(IOException("timeout"), listOf(ApiException("NOT_FOUND", "start")))
        assertEquals("timeout", failure { start(never) }.message)
    }

    @Test
    fun `a look that fails keeps the last word, and a server gone a minute ends it`() = runTest {
        val flaky = FakeStarts(
            status(StartPhase.CONTENT),
            listOf(IOException("blip"), status(StartPhase.READY, session = SESSION)),
        )
        val seen = mutableListOf<StartPhase>()
        assertSame(SESSION, start(flaky, seen))
        assertEquals(listOf(StartPhase.CONTENT, StartPhase.READY), seen)
        val gone = FakeStarts(status(StartPhase.CONTENT), listOf(IOException("unreachable")))
        assertEquals("unreachable", failure { start(gone) }.message)
        assertEquals(StartGameDefaults.UNANSWERED_MS, currentTime - 2 * StartGameDefaults.POLL_MS)
    }

    @Test
    fun `ready without this game's session means another start replaced it`() = runTest {
        val api = FakeStarts(status(StartPhase.READY), emptyList())
        assertTrue(failure { start(api) } is StartFailed)
    }

    private suspend fun failure(block: suspend () -> Unit): Exception {
        try {
            block()
        } catch (e: Exception) {
            return e
        }
        fail("expected a failure")
        error("unreachable")
    }

    private companion object {
        val SESSION = SessionInfo(
            "s7",
            7,
            "nes",
            "Nova",
            "fceumm",
            256,
            240,
            60.0,
            false,
            1,
            1,
        )
        val ICE = listOf(IceServer(listOf("turn:relay"), "u", "c"))
    }
}
