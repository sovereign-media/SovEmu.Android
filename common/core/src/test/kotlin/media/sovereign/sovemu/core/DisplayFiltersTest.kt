package media.sovereign.sovemu.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import media.sovereign.sovemu.core.graphql.type.DisplayFilter as DisplayFilterValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The filters' contract (DISPLAY_FILTERS.md) and [DisplayFiltersModel], against a fake API. */
class DisplayFiltersTest {
    /** Runs each launched block at once, on the test's thread. */
    private val now = CoroutineScope(Dispatchers.Unconfined)

    private class FakeFilters : DisplayFilterService {
        val saved = mutableMapOf("snes" to DisplayFilter.CRT)
        val calls = mutableListOf<String>()
        var fail: String? = null

        override suspend fun displayFilters(): Map<String, DisplayFilter> {
            fail?.let { throw ApiException("UNAVAILABLE", it) }
            return saved.toMap()
        }

        override suspend fun setDisplayFilter(
            system: String,
            filter: DisplayFilter,
        ): DisplayFilter {
            fail?.let { throw ApiException("BAD_REQUEST", it) }
            calls += "$system $filter"
            saved[system] = filter
            return filter
        }
    }

    @Test
    fun theSpecsOrderAndLabels() {
        assertEquals(
            listOf("Sharp pixels", "Smooth", "Scanlines", "CRT", "Handheld LCD", "Composite"),
            DisplayFilter.entries.map { it.label },
        )
        assertEquals(DisplayFilter.SHARP, DisplayFilter.DEFAULT)
    }

    @Test
    fun everyFilterIsOneTheSchemaHasAndBack() {
        val schema = DisplayFilterValue.knownEntries.map { it.rawValue }
        assertEquals(schema, DisplayFilter.entries.map { it.name })
        for (f in DisplayFilter.entries) {
            assertEquals(f, DisplayFilter.of(DisplayFilterValue.safeValueOf(f.name).rawValue))
        }
    }

    @Test
    fun aFilterThisAppDoesNotKnowIsSharp() {
        assertEquals(DisplayFilter.SHARP, DisplayFilter.of("VECTOR"))
        assertEquals(DisplayFilter.SHARP, DisplayFilter.of(DisplayFilterValue.UNKNOWN__.rawValue))
        assertEquals(DisplayFilter.LCD, DisplayFilter.of("LCD"))
    }

    @Test
    fun loadsThenAChoiceShowsAtOnceAndIsSaved() {
        val api = FakeFilters()
        val model = DisplayFiltersModel(api, now)
        assertFalse(model.loaded.value)
        assertEquals("nothing read yet", DisplayFilter.SHARP, model.filterFor("snes"))
        model.load()
        assertTrue(model.loaded.value)
        assertEquals(DisplayFilter.CRT, model.filterFor("snes"))
        assertEquals("no choice", DisplayFilter.SHARP, model.filterFor("gb"))
        model.set("gb", DisplayFilter.LCD)
        assertEquals(DisplayFilter.LCD, model.filterFor("gb"))
        assertEquals(listOf("gb LCD"), api.calls)
        assertNull(model.message.value)
    }

    @Test
    fun aChoiceTheServerRefusesStaysShownAndSaysSo() {
        val api = FakeFilters()
        val model = DisplayFiltersModel(api, now)
        api.fail = "down"
        model.load()
        assertTrue("answered, if only with an error", model.loaded.value)
        assertEquals("Could not load display filters: down", model.message.value)
        assertEquals(DisplayFilter.SHARP, model.filterFor("snes"))
        model.set("snes", DisplayFilter.COMPOSITE)
        assertEquals(DisplayFilter.COMPOSITE, model.filterFor("snes"))
        assertEquals("Display filter not saved: down", model.message.value)
        api.fail = null
        model.set("snes", DisplayFilter.SMOOTH)
        assertNull(model.message.value)
    }
}
