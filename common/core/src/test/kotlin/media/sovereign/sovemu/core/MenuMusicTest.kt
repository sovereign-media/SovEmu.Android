package media.sovereign.sovemu.core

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
}
