package media.sovereign.sovemu.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuMusicTest {
    private var now = 0L
    private val list = MenuTracks({ now })
    private fun tracks(vararg ids: String, sig: Int = 1) =
        ids.map { MenuTrack(it, "https://sovemu.test/media/music/$it?Sov-Signature=$sig") }

    @Test
    fun isReadOnceAnHourSoNoSignedUrlIsKeptPastItsExpiry() {
        assertTrue("never read", list.stale())
        list.update(tracks("007"))
        now += MENU_TRACKS_MAX_AGE_MS - 1
        assertFalse(list.stale())
        now += 1
        assertTrue(list.stale())
    }

    @Test
    fun aListWhoseTracksAllFailedIsReadAgainAtOnce() {
        list.update(tracks("007"))
        list.forget()
        assertTrue(list.stale())
        assertFalse("nothing to keep a place in", list.update(tracks("007")))
    }

    @Test
    fun theSameTracksWithRenewedUrlsKeepThePlayersPlace() {
        // A list read again only renews the URLs: the track playing must not start over.
        assertFalse("nothing before", list.update(tracks("007", "title")))
        assertTrue(list.update(tracks("title", "007", sig = 2)))
        assertFalse("a track added", list.update(tracks("007", "title", "boss", sig = 3)))
        assertFalse("none now", list.update(emptyList()))
        assertFalse("none before", list.update(emptyList()))
    }

    @Test
    fun theToastNamesTheArtistOnlyWhenThereIsOne() {
        val track = MenuTrack("x", "https://sovemu.test/media/music/x", "Green Hill Zone")
        assertEquals("Masato Nakamura", track.copy(artist = "Masato Nakamura").shownArtist)
        assertNull(track.shownArtist)
        assertNull("blank is none", track.copy(artist = " ").shownArtist)
    }

    /** No track in [heard] within [MENU_TRACKS_APART] of its last play. */
    private fun assertSpaced(heard: List<String>) = heard.forEachIndexed { i, id ->
        val before = heard.subList(maxOf(0, i - MENU_TRACKS_APART), i)
        assertFalse("$id again after only $before in $heard", id in before)
    }

    @Test
    fun noTrackPlaysAgainUntilTwoOthersHaveAcrossEveryReshuffle() {
        for (n in listOf(3, 4, 6, 12)) {
            val ids = List(n) { "t$it" }
            for (seed in 1..50) {
                val random = Random(seed)
                var recent = emptyList<String>()
                val heard = mutableListOf<String>()
                // As the player goes round: each new round starts with the track it wrapped to.
                var order = spacedShuffle(ids, recent, random)
                repeat(8) { round ->
                    if (round > 0) {
                        order =
                            spacedShuffle(order, recent.played(order[0]), random, first = order[0])
                    }
                    for (id in order) {
                        heard += id
                        recent = recent.played(id)
                    }
                }
                assertSpaced(heard)
            }
        }
    }

    @Test
    fun aNewOrderKeepsAwayFromTheTracksPlayedLast() {
        // The last launch's last two (kept on the device), or the list's tracks changing.
        for (seed in 1..50) {
            val order = spacedShuffle(listOf("a", "b", "c", "d"), listOf("c", "d"), Random(seed))
            assertEquals(listOf("a", "b", "c", "d"), order.sorted())
            assertSpaced(listOf("c", "d") + order)
        }
    }

    @Test
    fun fewTracksPlayAsWellAsTheyCan() {
        assertEquals(listOf("b", "a"), spacedShuffle(listOf("a", "b"), listOf("a"), Random(1)))
        assertEquals(listOf("a"), spacedShuffle(listOf("a"), listOf("a"), Random(1)))
        assertEquals(emptyList<String>(), spacedShuffle(emptyList(), listOf("a"), Random(1)))
        assertEquals(
            listOf("a", "b"),
            listOf("b", "a", "b").fold(emptyList<String>()) { r, id ->
                r.played(id)
            },
        )
    }
}
