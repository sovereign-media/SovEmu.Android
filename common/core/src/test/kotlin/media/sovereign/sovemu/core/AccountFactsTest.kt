package media.sovereign.sovemu.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Account screen's facts as it writes them: dates, saves, uptime, and what's not known. */
class AccountFactsTest {
    private val facts = AccountFacts(
        username = "bruce",
        admin = true,
        joinedAt = "2026-12-01 16:51:40",
        gamesPlayed = 7,
        lastPlayedAt = null,
        saveBytes = 3.4 * 1024 * 1024,
        saveFiles = 12,
        serverVersion = "0.1.0",
        serverRevision = "83f682f9c0ffee",
        serverStartedAt = 1_000_000.0,
    )

    @Test
    fun datesAreLocal() {
        assertEquals("1 Dec 2026", AccountText.date("2026-12-01 16:51:40", ZoneOffset.UTC))
        // Late on the 31st in UTC is already the new year east of it.
        assertEquals(
            "1 Jan 2027",
            AccountText.date("2026-12-31 23:30:00", ZoneId.of("Europe/Berlin")),
        )
        assertEquals("9 Sep 2026", AccountText.date("2026-09-09 12:00:00", ZoneOffset.UTC))
        assertNull(AccountText.date(null, ZoneOffset.UTC))
        assertNull(AccountText.date("yesterday", ZoneOffset.UTC))
    }

    @Test
    fun savesCountFilesAndBytes() {
        assertEquals("12 files · 3.4 MB", AccountText.saves(12, 3.4 * 1024 * 1024))
        assertEquals("1 file · 820 KB", AccountText.saves(1, 820.0 * 1024))
        assertEquals("None", AccountText.saves(0, 0.0))
    }

    @Test
    fun uptimeKeepsTheTwoLargestUnits() {
        fun up(d: Long, h: Long, m: Long) = AccountText.uptime(
            Duration.ofDays(d).plusHours(h).plusMinutes(m).plusSeconds(20),
        )
        assertEquals("3 days, 4 hours", up(3, 4, 12))
        assertEquals("1 day", up(1, 0, 5))
        assertEquals("5 hours, 12 minutes", up(0, 5, 12))
        assertEquals("1 hour, 1 minute", up(0, 1, 1))
        assertEquals("2 hours", up(0, 2, 0))
        assertEquals("2 minutes", up(0, 0, 2))
        assertEquals("less than a minute", up(0, 0, 0))
        // From the server's start time; a clock behind the server's never goes negative.
        val now = Instant.ofEpochSecond(1_000_000 + 2 * 3600 + 15 * 60)
        assertEquals("2 hours, 15 minutes", AccountText.uptime(1_000_000.0, now))
        assertEquals(
            "less than a minute",
            AccountText.uptime(1_000_000.0, Instant.ofEpochSecond(999_000)),
        )
    }

    @Test
    fun theScreensaverChoices() {
        assertEquals(
            listOf("After 3 minutes", "After 5 minutes", "After 10 minutes", "Off"),
            listOf(3, 5, 10, 0).map(AccountText::screensaver),
        )
        assertEquals("After 1 minute", AccountText.screensaver(1))
    }

    private fun profile(facts: AccountFacts?, failed: Boolean = false) = ProfileFacts.of(
        facts,
        failed,
        user = "bruce",
        admin = false,
        device = "Pixel 9",
        appVersion = "0.1.0 (abc1234)",
        server = "https://emu.example",
        zone = ZoneOffset.UTC,
    )

    @Test
    fun theProfileOnceTheServerHasAnswered() {
        val p = profile(facts)
        assertEquals("bruce", p.username)
        assertEquals("Admin", p.role)
        assertEquals("1 Dec 2026", p.memberSince)
        assertEquals("7", p.gamesPlayed)
        assertEquals("Never", p.lastPlayed)
        assertEquals("12 files · 3.4 MB", p.saves)
        assertEquals("0.1.0 (83f682f)", p.serverVersion)
        assertEquals("0.1.0", profile(facts.copy(serverRevision = null)).serverVersion)
        assertEquals("—", profile(facts.copy(joinedAt = null)).memberSince)
    }

    @Test
    fun loadingThenFailedAndTheAppsOwnFactsNeverWait() {
        val loading = profile(null)
        // The names come from the sign-in until the server answers.
        assertEquals("bruce", loading.username)
        assertEquals("Viewer", loading.role)
        assertEquals("…", loading.memberSince)
        assertEquals("…", loading.serverVersion)
        assertEquals("Pixel 9", loading.device)
        assertEquals("0.1.0 (abc1234)", loading.appVersion)
        assertEquals("https://emu.example", loading.server)
        val failed = profile(null, failed = true)
        assertEquals("Unavailable", failed.gamesPlayed)
        assertEquals("Unavailable", failed.saves)
        assertEquals("Pixel 9", failed.device)
        assertEquals("…", ProfileFacts.uptime(null, failed = false, Instant.EPOCH))
        assertEquals("Unavailable", ProfileFacts.uptime(null, failed = true, Instant.EPOCH))
        val blank = ProfileFacts.of(null, false, null, null, "", "", "", ZoneOffset.UTC)
        assertNull(blank.username)
        assertNull(blank.role)
        assertEquals("—", blank.server)
    }
}
