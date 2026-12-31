package app.farma.android

import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.domain.ReportSeeder
import app.farma.android.domain.ReportValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportSeederTest {
    private val farm = "Mwamba Piggery"
    private val reporter = "Chanda"
    private val now = 1_798_649_999_000L

    @Test
    fun `new farm starts from the familiar default rows with every number at zero`() {
        val report = ReportSeeder.blank("2026-12-30", farm, reporter, now)
        assertEquals("2026-12-30", report.reportDate)
        assertEquals(farm, report.farmName)
        assertEquals(reporter, report.reporterName)
        assertEquals(now, report.updatedAt)
        assertEquals(listOf("Pig", "Goat", "Sheep", "V.chicken", "Ducks", "Geese", "Guineafowl"), report.livestock.map { it.species })
        assertTrue(report.livestock.all { it.count == 0 })
        assertEquals(Events(), report.events)
        assertEquals(listOf("Maize", "No. 3", "Weaner", "Grower", "W. Pellet"), report.feeds.map { it.name })
        assertTrue(report.feeds.all { it.balance == 0.0 && it.usedToday == 0.0 })
        assertEquals(emptyList<String>(), ReportValidator.validate(report, Fixtures.TODAY))
    }

    @Test
    fun `new day carries species counts and feed balances but resets usage and events`() {
        val previous = Fixtures.exampleReport(date = "2026-12-29").copy(
            farmName = "Old Name",
            reporterName = "Old Reporter",
            livestock = listOf(
                LivestockRow("Pig", 649),
                LivestockRow("Goat", 9),
                LivestockRow("Custom bird", 12),
            ),
            events = Events(births = 3, mortality = 1, sold = 2, culled = 2),
            feeds = listOf(
                FeedRow("Maize", 12.5, 4.0),
                FeedRow("No. 3", 30.25, 30.0),
                FeedRow("Special mix", 0.5, 0.5),
            ),
            updatedAt = 111L,
        )

        val next = ReportSeeder.seed("2026-12-30", previous, farm, reporter, now)

        assertEquals("2026-12-30", next.reportDate)
        assertEquals(farm, next.farmName)
        assertEquals(reporter, next.reporterName)
        assertEquals(now, next.updatedAt)
        // Species list and counts from the latest earlier report, including custom rows.
        assertEquals(listOf("Pig" to 649, "Goat" to 9, "Custom bird" to 12), next.livestock.map { it.species to it.count })
        // Feed list and balances carried over, including custom rows; used today reset.
        assertEquals(listOf("Maize" to 12.5, "No. 3" to 30.25, "Special mix" to 0.5), next.feeds.map { it.name to it.balance })
        assertTrue(next.feeds.all { it.usedToday == 0.0 })
        // Changes reset.
        assertEquals(Events(), next.events)
    }

    @Test
    fun `seed without a previous report falls back to defaults`() {
        val seeded = ReportSeeder.seed("2026-12-30", null, farm, reporter, now)
        assertEquals(ReportSeeder.blank("2026-12-30", farm, reporter, now), seeded)
    }

    @Test
    fun `balances carry over after fractional use and the seeded report is valid`() {
        val previous = Fixtures.minimal(date = "2026-12-29").copy(
            livestock = listOf(LivestockRow("Pig", 10)),
            feeds = listOf(FeedRow("Maize", 4.75, 0.5), FeedRow("No. 3", 9.1, 0.9)),
        )
        val next = ReportSeeder.seed("2026-12-30", previous, farm, reporter, now)
        assertEquals(listOf("Maize" to 4.75, "No. 3" to 9.1), next.feeds.map { it.name to it.balance })
        assertEquals(listOf(0.0, 0.0), next.feeds.map { it.usedToday })
        assertEquals(emptyList<String>(), ReportValidator.validate(next, Fixtures.TODAY))
    }

    @Test
    fun `seeding is independent of the previous farm and reporter names and timestamp`() {
        val previous = Fixtures.exampleReport(date = "2026-12-01").copy(farmName = "Other", reporterName = "Someone")
        val next = ReportSeeder.seed("2026-12-02", previous, "  New Farm  ", "", 5L)
        assertEquals("  New Farm  ", next.farmName)
        assertEquals("", next.reporterName)
        assertEquals(5L, next.updatedAt)
        assertEquals(previous.livestock.map { it.species to it.count }, next.livestock.map { it.species to it.count })
    }

    @Test
    fun `default lists are unique and within contract limits`() {
        assertEquals(ReportSeeder.DEFAULT_SPECIES.size, ReportSeeder.DEFAULT_SPECIES.map { it.lowercase() }.toSet().size)
        assertEquals(ReportSeeder.DEFAULT_FEEDS.size, ReportSeeder.DEFAULT_FEEDS.map { it.lowercase() }.toSet().size)
        assertTrue(ReportSeeder.DEFAULT_SPECIES.all { it.length in 1..40 })
        assertTrue(ReportSeeder.DEFAULT_FEEDS.all { it.length in 1..50 })
    }
}
