package app.farma.android

import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.domain.ReportFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportFormatterTest {

    @Test
    fun `example farm matches the familiar daily report format exactly`() {
        val expected = """
            FARMA DAILY REPORT
            Sample Farm
            30/12/2026

            LIVESTOCK COUNT

            Pig: 649
            Goat: 9
            Sheep: 35
            V.chicken: 4
            Ducks: 36
            Geese: 9
            Guineafowl: 4

            Births: 0
            Mortality: 0
            Sold: 0
            Culled: 2

            FEED BALANCE

            Maize: 0
            No. 3: 0
            Weaner: 0
            Grower: 0
            W. Pellet: 0

            FEED BAGS USED TODAY

            Maize: 4
            No. 3: 30
            Weaner: 1
            Grower: 1
            W. Pellet: 0.5

            — Recorded with Farma
        """.trimIndent() + "\n"

        assertEquals(expected, ReportFormatter.format(Fixtures.exampleReport()))
    }

    @Test
    fun `contract example report renders the familiar sections`() {
        val expected = """
            FARMA DAILY REPORT
            Mwamba Piggery
            30/12/2026

            LIVESTOCK COUNT

            Pig: 649
            Goat: 9

            Births: 0
            Mortality: 0
            Sold: 0
            Culled: 2

            FEED BALANCE

            Maize: 0
            No. 3: 0

            FEED BAGS USED TODAY

            Maize: 4
            No. 3: 30

            — Recorded with Farma
        """.trimIndent() + "\n"

        assertEquals(expected, ReportFormatter.format(Fixtures.contractReport()))
    }

    @Test
    fun `section order and the footer are stable`() {
        val text = ReportFormatter.format(Fixtures.exampleReport())
        val order = listOf(
            "FARMA DAILY REPORT",
            "Sample Farm",
            "30/12/2026",
            "LIVESTOCK COUNT",
            "Pig: 649",
            "Guineafowl: 4",
            "Births: 0",
            "Mortality: 0",
            "Sold: 0",
            "Culled: 2",
            "FEED BALANCE",
            "Maize: 0",
            "W. Pellet: 0",
            "FEED BAGS USED TODAY",
            "Maize: 4",
            "W. Pellet: 0.5",
            "— Recorded with Farma",
        )
        var last = -1
        for (part in order) {
            val at = text.indexOf(part)
            assertTrue("missing [$part] in\n$text", at >= 0)
            assertTrue("[$part] out of order", at > last)
            last = at
        }
        assertTrue(text.endsWith("\n— Recorded with Farma\n"))
        assertTrue(text.startsWith("FARMA DAILY REPORT\nSample Farm\n30/12/2026\n\nLIVESTOCK COUNT\n\n"))
        // Blank line between the species block and the change counters, and before each feed section.
        assertTrue(text.contains("Guineafowl: 4\n\nBirths: 0"))
        assertTrue(text.contains("Culled: 2\n\nFEED BALANCE\n\n"))
        assertTrue(text.contains("W. Pellet: 0\n\nFEED BAGS USED TODAY\n\n"))
        // No ATTENTION block or other v0.1 extras in the simple report.
        assertTrue(!text.contains("ATTENTION"))
    }

    @Test
    fun `numbers are compact without trailing zeros or separators`() {
        val report = Fixtures.minimal().copy(
            livestock = listOf(LivestockRow("Pig", 1_000_000), LivestockRow("Goat", 0)),
            events = Events(births = 1, mortality = 2, sold = 1_000_000, culled = 0),
            feeds = listOf(
                FeedRow("Maize", 0.25, 0.05),
                FeedRow("No. 3", 1.25, 0.10),
                FeedRow("Weaner", 100.0, 0.5),
                FeedRow("Grower", 1_000_000.5, 9_999_999.99),
                FeedRow("W. Pellet", 0.0, 0.0),
            ),
        )
        val text = ReportFormatter.format(report)
        assertTrue(text.contains("Pig: 1000000"))
        assertTrue(text.contains("Goat: 0"))
        assertTrue(text.contains("Births: 1\nMortality: 2\nSold: 1000000\nCulled: 0\n"))
        val balance = text.substringAfter("FEED BALANCE\n\n").substringBefore("\n\nFEED BAGS USED TODAY")
        assertEquals(
            listOf("Maize: 0.25", "No. 3: 1.25", "Weaner: 100", "Grower: 1000000.5", "W. Pellet: 0"),
            balance.lines(),
        )
        val used = text.substringAfter("FEED BAGS USED TODAY\n\n").substringBefore("\n\n— Recorded with Farma")
        assertEquals(
            listOf("Maize: 0.05", "No. 3: 0.1", "Weaner: 0.5", "Grower: 9999999.99", "W. Pellet: 0"),
            used.lines(),
        )
    }

    @Test
    fun `row order is the user's order`() {
        val report = Fixtures.minimal().copy(
            livestock = listOf(LivestockRow("Goat", 3), LivestockRow("Pig", 1), LivestockRow("Ducks", 2)),
            feeds = listOf(FeedRow("W. Pellet", 0.0, 0.0), FeedRow("Maize", 0.0, 0.0)),
        )
        val text = ReportFormatter.format(report)
        val speciesBlock = text.substringAfter("LIVESTOCK COUNT\n\n").substringBefore("\n\nBirths")
        assertEquals(listOf("Goat: 3", "Pig: 1", "Ducks: 2"), speciesBlock.lines())
        val feedBlock = text.substringAfter("FEED BALANCE\n\n").substringBefore("\n\nFEED BAGS USED TODAY")
        assertEquals(listOf("W. Pellet: 0", "Maize: 0"), feedBlock.lines())
    }

    @Test
    fun `display date is dd slash MM slash yyyy and the reporter name is not in the body`() {
        val text = ReportFormatter.format(Fixtures.exampleReport(date = "2027-01-05"))
        assertTrue(text.contains("\nSample Farm\n05/01/2027\n\n"))
        assertTrue(!text.contains("Chanda"))
    }

    @Test
    fun `blank farm name falls back to Farma`() {
        val text = ReportFormatter.format(Fixtures.minimal().copy(farmName = "   "))
        assertTrue(text.startsWith("FARMA DAILY REPORT\nFarma\n30/12/2026\n"))
    }
}
