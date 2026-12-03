package media.sovereign.sovemu.core

import kotlinx.coroutines.runBlocking
import media.sovereign.sovemu.core.graphql.fragment.GameFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkTest {
    @Test
    fun aLinkIsTheWebClientsUrlOnTheAppsScheme() {
        assertEquals(
            DeepLink("192.168.1.5:8080", LinkTarget.System("snes", 42)),
            DeepLink.parse("sovemu://192.168.1.5:8080/system/?id=snes&game=42"),
        )
        assertEquals(
            DeepLink("emu.example.com", LinkTarget.Game(7)),
            DeepLink.parse("sovemu://emu.example.com/?game=7"),
        )
        assertEquals(
            DeepLink("emu.example.com", LinkTarget.Game(7)),
            DeepLink.parse("sovemu://emu.example.com/?details=7"),
        )
        assertEquals(LinkTarget.Home, DeepLink.parse("sovemu://emu.example.com")?.target)
        assertEquals(
            LinkTarget.Search("mario kart"),
            DeepLink.parse("sovemu://emu.example.com/search/?q=mario%20kart")?.target,
        )
        assertEquals(
            LinkTarget.Search("zelda & link"),
            DeepLink.parse("sovemu://emu.example.com/search?q=zelda+%26+link")?.target,
        )
    }

    @Test
    fun playSaysHowTheGameStarts() {
        fun start(query: String) =
            (DeepLink.parse("sovemu://h/play/?game=3$query")?.target as LinkTarget.Play).start
        assertEquals(LinkStart.Continue, start("&start=continue"))
        assertEquals(LinkStart.New, start("&start=new"))
        assertEquals(LinkStart.Slot(2), start("&start=2"))
        assertEquals(LinkStart.Ask, start(""))
        assertEquals(LinkStart.Ask, start("&start=sideways"))
        assertNull(DeepLink.parse("sovemu://h/play/"))
    }

    @Test
    fun aServerUnderAPathKeepsItsPath() {
        assertEquals(
            DeepLink("example.com/sovemu", LinkTarget.System("nes")),
            DeepLink.parse("sovemu://Example.com/sovemu/system/?id=nes"),
        )
        assertEquals(
            DeepLink("example.com/sovemu", LinkTarget.Home),
            DeepLink.parse("sovemu://example.com/sovemu/"),
        )
    }

    @Test
    fun anythingElseIsNotALink() {
        assertNull(DeepLink.parse("https://emu.example.com/?game=7"))
        assertNull(DeepLink.parse("media.sovereign.sovemu:/oauth2redirect?code=x"))
        assertNull(DeepLink.parse("sovemu:///system/?id=nes"))
        assertNull(DeepLink.parse("sovemu://h/system/"))
        assertNull(DeepLink.parse("sovemu://h /bad"))
        // A game ID that is not a positive number opens Home rather than a game.
        assertEquals(LinkTarget.Home, DeepLink.parse("sovemu://h/?game=-1")?.target)
        assertEquals(LinkTarget.Home, DeepLink.parse("sovemu://h/?game=abc")?.target)
    }

    @Test
    fun aLinkLandsOnTheServerItNames() {
        val home = account("a", "http://192.168.1.5:8080")
        val away = account("b", "https://emu.example.com:443")
        val accounts = listOf(home, away)
        val here = DeepLink.parse("sovemu://192.168.1.5:8080/?game=1")!!
        assertEquals(LinkLanding.Here, LinkLanding.of(here, accounts, "http://192.168.1.5:8080"))
        // The default port matches an address that names it.
        val there = DeepLink.parse("sovemu://emu.example.com/?game=1")!!
        val landing = LinkLanding.of(there, accounts, "http://192.168.1.5:8080")
        assertTrue(landing is LinkLanding.Move)
        assertEquals("https://emu.example.com:443", (landing as LinkLanding.Move).server.address)
        val elsewhere = DeepLink.parse("sovemu://192.168.1.6:8080/?game=1")!!
        assertEquals(
            LinkLanding.Unknown,
            LinkLanding.of(elsewhere, accounts, "http://192.168.1.5:8080"),
        )
        // A different port is a different server.
        val otherPort = DeepLink.parse("sovemu://192.168.1.5:9090/")!!
        assertEquals(
            LinkLanding.Unknown,
            LinkLanding.of(otherPort, accounts, "http://192.168.1.5:8080"),
        )
    }

    @Test
    fun aGamesLinkOpensItsPanelAndPlayIsOverIt() = runBlocking {
        val mario = game(3, "Super Mario Bros.", system = "nes")
        val service = LinkService { id -> if (id == 3) mario else error("no game $id") }
        assertEquals(
            listOf(LinkStep.System("nes", 3)),
            LinkPlan.of(LinkTarget.Game(3), service),
        )
        assertEquals(
            listOf(LinkStep.System("nes", 3), LinkStep.Play(mario, LinkStart.Slot(1))),
            LinkPlan.of(LinkTarget.Play(3, LinkStart.Slot(1)), service),
        )
        assertEquals(emptyList<LinkStep>(), LinkPlan.of(LinkTarget.Home, service))
        assertEquals(
            listOf(LinkStep.Search("zelda")),
            LinkPlan.of(LinkTarget.Search("zelda"), service),
        )
    }

    @Test
    fun continueWithNothingToContinueStartsAfresh() = runBlocking {
        val fresh = game(3, "Tetris")
        val saved = fresh.copy(autoSave = GameFields.AutoSave(0, 1.7e9, "/s", null))
        val play = LinkTarget.Play(3, LinkStart.Continue)
        assertEquals(LinkStart.New, (LinkPlan.of(play) { fresh }.last() as LinkStep.Play).start)
        assertEquals(
            LinkStart.Continue,
            (LinkPlan.of(play) { saved }.last() as LinkStep.Play).start,
        )
    }

    private fun account(id: String, server: String) =
        StoredAccount(id, "sub-$id", server, clientId = null, userName = id, lastUsedAt = 0)
}
