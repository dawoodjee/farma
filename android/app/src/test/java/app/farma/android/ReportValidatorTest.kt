package app.farma.android

import app.farma.android.data.EventKind
import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.data.MAX_COUNT
import app.farma.android.data.MAX_FEED_QTY
import app.farma.android.data.Report
import app.farma.android.domain.Dates
import app.farma.android.domain.ReportValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportValidatorTest {
    private val today = Fixtures.TODAY

    private fun errors(report: Report, on: LocalDate = today): List<String> = ReportValidator.validate(report, on)

    private fun assertHas(report: Report, needle: String, on: LocalDate = today) {
        val all = errors(report, on)
        assertTrue("expected error containing [$needle] but got $all", all.any { it.contains(needle) })
    }

    // ---- valid reports ----------------------------------------------------------------

    @Test
    fun `example farm report is valid`() {
        assertEquals(emptyList<String>(), errors(Fixtures.exampleReport()))
    }

    @Test
    fun `contract example report is valid`() {
        assertEquals(emptyList<String>(), errors(Fixtures.contractReport()))
    }

    @Test
    fun `minimal report with blank reporter is valid`() {
        assertEquals(emptyList<String>(), errors(Fixtures.minimal()))
    }

    @Test
    fun `date bounds are inclusive and allow one day of slack`() {
        assertEquals(emptyList<String>(), errors(Fixtures.minimal(date = "2000-01-01")))
        assertEquals(emptyList<String>(), errors(Fixtures.minimal(date = today.toString())))
        assertEquals(emptyList<String>(), errors(Fixtures.minimal(date = today.plusDays(1).toString())))
        assertHas(Fixtures.minimal(date = "1999-12-31"), "report_date: cannot be before 2000-01-01")
        assertHas(Fixtures.minimal(date = today.plusDays(2).toString()), "report_date: cannot be more than 1 day in the future")
    }

    @Test
    fun `report dates must be real ISO calendar dates`() {
        for (bad in listOf("2026-02-30", "2026-13-01", "2026-00-10", "2026-2-3", "30/12/2026", "2026-12-30T00:00", "", "not-a-date")) {
            assertHas(Fixtures.minimal(date = bad), "report_date: must be a real date in YYYY-MM-DD format")
        }
        // Leap day is real; the next year's is not. Use a clock well after each date so the
        // "not more than 1 day ahead" rule does not interfere.
        assertEquals(emptyList<String>(), errors(Fixtures.minimal(date = "2028-02-29"), LocalDate.of(2028, 3, 1)))
        assertHas(Fixtures.minimal(date = "2027-02-29"), "report_date: must be a real date", LocalDate.of(2027, 3, 1))
    }

    // ---- farm / reporter names --------------------------------------------------------

    @Test
    fun `farm name is required and trimmed to 80 characters`() {
        assertHas(Fixtures.minimal().copy(farmName = ""), "farm_name: is required")
        assertHas(Fixtures.minimal().copy(farmName = "   "), "farm_name: is required")
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(farmName = "F".repeat(80))))
        assertHas(Fixtures.minimal().copy(farmName = "F".repeat(81)), "farm_name: must be 80 characters or fewer")
        // The contract trims first, so surrounding spaces do not count toward the limit.
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(farmName = "  " + "F".repeat(80) + "  ")))
    }

    @Test
    fun `reporter name may be blank and is capped at 80 characters`() {
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(reporterName = "")))
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(reporterName = "R".repeat(80))))
        assertHas(Fixtures.minimal().copy(reporterName = "R".repeat(81)), "reporter_name: must be 80 characters or fewer")
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(reporterName = "  " + "R".repeat(80) + "  ")))
    }

    // ---- livestock --------------------------------------------------------------------

    @Test
    fun `livestock requires between 1 and 50 rows`() {
        assertHas(Fixtures.minimal().copy(livestock = emptyList()), "livestock: at least one species row is required")
        val fifty = (1..50).map { LivestockRow("Species $it", 0) }
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(livestock = fifty)))
        val fiftyOne = (1..51).map { LivestockRow("Species $it", 0) }
        assertHas(Fixtures.minimal().copy(livestock = fiftyOne), "livestock: at most 50 species rows are allowed")
    }

    @Test
    fun `species names are trimmed, required and capped at 40 characters`() {
        assertHas(Fixtures.minimal().copy(livestock = listOf(LivestockRow("", 0))), "livestock[0].species: is required")
        assertHas(Fixtures.minimal().copy(livestock = listOf(LivestockRow("   ", 0))), "livestock[0].species: is required")
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(livestock = listOf(LivestockRow("S".repeat(40), 0)))))
        assertHas(Fixtures.minimal().copy(livestock = listOf(LivestockRow("S".repeat(41), 0))), "livestock[0].species: must be 40 characters or fewer")
        // Surrounding spaces are trimmed before the length check.
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(livestock = listOf(LivestockRow("  " + "S".repeat(40) + "  ", 0)))))
    }

    @Test
    fun `species names are unique ignoring case and surrounding spaces`() {
        val dup = listOf(LivestockRow("Pig", 1), LivestockRow("pig", 2))
        assertHas(Fixtures.minimal().copy(livestock = dup), "livestock[1].species: duplicate species \"pig\"")
        val dupTrimmed = listOf(LivestockRow("Pig", 1), LivestockRow("  PIG  ", 2))
        assertHas(Fixtures.minimal().copy(livestock = dupTrimmed), "livestock[1].species: duplicate species \"PIG\"")
        val distinct = listOf(LivestockRow("Pig", 1), LivestockRow("Pigs", 2), LivestockRow("Goat", 0))
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(livestock = distinct)))
    }

    @Test
    fun `species counts are 0 to 1000000`() {
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(livestock = listOf(LivestockRow("Pig", 0)))))
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(livestock = listOf(LivestockRow("Pig", MAX_COUNT)))))
        assertHas(Fixtures.minimal().copy(livestock = listOf(LivestockRow("Pig", -1))), "livestock[0].count: must be a whole number between 0 and 1000000")
        assertHas(Fixtures.minimal().copy(livestock = listOf(LivestockRow("Pig", MAX_COUNT + 1))), "livestock[0].count: must be a whole number between 0 and 1000000")
    }

    // ---- today's changes --------------------------------------------------------------

    @Test
    fun `all four change counters are 0 to 1000000`() {
        for (kind in EventKind.entries) {
            assertEquals("zero ${kind.label}", emptyList<String>(), errors(Fixtures.minimal().copy(events = Events().with(kind, 0))))
            assertEquals("max ${kind.label}", emptyList<String>(), errors(Fixtures.minimal().copy(events = Events().with(kind, MAX_COUNT))))
            assertHas(
                Fixtures.minimal().copy(events = Events().with(kind, -1)),
                "events.${kind.payloadKey}: must be a whole number between 0 and 1000000",
            )
            assertHas(
                Fixtures.minimal().copy(events = Events().with(kind, MAX_COUNT + 1)),
                "events.${kind.payloadKey}: must be a whole number between 0 and 1000000",
            )
        }
    }

    @Test
    fun `every invalid change counter is reported`() {
        val report = Fixtures.minimal().copy(events = Events(births = -1, mortality = -2, sold = MAX_COUNT + 1, culled = -3))
        val all = errors(report)
        assertEquals(
            listOf(
                "events.births: must be a whole number between 0 and 1000000",
                "events.mortality: must be a whole number between 0 and 1000000",
                "events.sold: must be a whole number between 0 and 1000000",
                "events.culled: must be a whole number between 0 and 1000000",
            ),
            all,
        )
    }

    // ---- feeds ------------------------------------------------------------------------

    @Test
    fun `feeds require between 1 and 50 rows`() {
        assertHas(Fixtures.minimal().copy(feeds = emptyList()), "feeds: at least one feed row is required")
        val fifty = (1..50).map { FeedRow("Feed $it", 0.0, 0.0) }
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(feeds = fifty)))
        val fiftyOne = (1..51).map { FeedRow("Feed $it", 0.0, 0.0) }
        assertHas(Fixtures.minimal().copy(feeds = fiftyOne), "feeds: at most 50 feed rows are allowed")
    }

    @Test
    fun `feed names are trimmed, required, capped at 50 and unique ignoring case`() {
        assertHas(Fixtures.minimal().copy(feeds = listOf(FeedRow("", 0.0, 0.0))), "feeds[0].name: is required")
        assertHas(Fixtures.minimal().copy(feeds = listOf(FeedRow("  ", 0.0, 0.0))), "feeds[0].name: is required")
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(feeds = listOf(FeedRow("F".repeat(50), 0.0, 0.0)))))
        assertHas(Fixtures.minimal().copy(feeds = listOf(FeedRow("F".repeat(51), 0.0, 0.0))), "feeds[0].name: must be 50 characters or fewer")
        val dup = listOf(FeedRow("Maize", 0.0, 0.0), FeedRow(" maize ", 0.0, 0.0))
        assertHas(Fixtures.minimal().copy(feeds = dup), "feeds[1].name: duplicate feed \"maize\"")
        val distinct = listOf(FeedRow("Maize", 0.0, 0.0), FeedRow("No. 3", 0.0, 0.0))
        assertEquals(emptyList<String>(), errors(Fixtures.minimal().copy(feeds = distinct)))
    }

    @Test
    fun `feed balance and used are 0 to 10000000 with at most two decimals`() {
        val valid = listOf(0.0, 0.1, 0.25, 0.5, 1.0, 4.75, 9999999.99, MAX_FEED_QTY)
        for (value in valid) {
            assertEquals("balance $value", emptyList<String>(), errors(Fixtures.minimal().copy(feeds = listOf(FeedRow("Maize", value, 0.0)))))
            assertEquals("used $value", emptyList<String>(), errors(Fixtures.minimal().copy(feeds = listOf(FeedRow("Maize", 0.0, value)))))
        }
        val bad = listOf(-0.01, -1.0, 0.125, 1.001, 10.005, MAX_FEED_QTY + 0.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 12345678.9)
        for (value in bad) {
            assertHas(
                Fixtures.minimal().copy(feeds = listOf(FeedRow("Maize", value, 0.0))),
                "feeds[0].balance: must be a number between 0 and 10000000 with at most 2 decimal places",
            )
            assertHas(
                Fixtures.minimal().copy(feeds = listOf(FeedRow("Maize", 0.0, value))),
                "feeds[0].used_today: must be a number between 0 and 10000000 with at most 2 decimal places",
            )
        }
    }

    @Test
    fun `contract example error paths match the server style`() {
        val report = Fixtures.exampleReport().copy(
            feeds = Fixtures.exampleReport().feeds.mapIndexed { i, row -> if (i == 1) row.copy(usedToday = 1.234) else row },
        )
        val all = errors(report)
        assertTrue(all.any { it.startsWith("feeds[1].used_today:") })
        assertTrue(all.any { it.contains("must be a number between 0 and 10000000 with at most 2 decimal places") })

        val empty = Fixtures.minimal().copy(livestock = emptyList(), feeds = emptyList())
        val allEmpty = errors(empty)
        assertTrue(allEmpty.contains("livestock: at least one species row is required"))
        assertTrue(allEmpty.contains("feeds: at least one feed row is required"))
    }

    @Test
    fun `updated_at must be a non-negative whole number`() {
        assertEquals(emptyList<String>(), errors(Fixtures.minimal(updatedAt = 0)))
        assertHas(Fixtures.minimal(updatedAt = -1), "updated_at: must be a non-negative whole number")
    }

    @Test
    fun `validator does not depend on the device clock when today is supplied`() {
        val date = "2026-12-30"
        assertEquals(emptyList<String>(), errors(Fixtures.minimal(date = date), LocalDate.of(2026, 12, 30)))
        assertFalse(errors(Fixtures.minimal(date = date), LocalDate.of(2026, 12, 28)).isEmpty())
        assertTrue(errors(Fixtures.minimal(date = date), LocalDate.of(2026, 12, 29)).isEmpty())
        // And the default uses the local date without throwing.
        assertTrue(ReportValidator.validate(Fixtures.exampleReport(date = Dates.todayIso())).isEmpty())
    }
}
