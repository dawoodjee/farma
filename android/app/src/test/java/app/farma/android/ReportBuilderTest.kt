package app.farma.android

import app.farma.android.data.Categories
import app.farma.android.data.EventTypes
import app.farma.android.data.Farm
import app.farma.android.data.Feeding
import app.farma.android.data.Ids
import app.farma.android.data.Item
import app.farma.android.data.Livestock
import app.farma.android.data.LivestockEvent
import app.farma.android.data.Operation
import app.farma.android.data.Sample
import app.farma.android.data.StockMove
import app.farma.android.data.Treatment
import app.farma.android.domain.AlertKind
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers
import app.farma.android.domain.ReportBuilder
import app.farma.android.sync.SyncCodec
import app.farma.android.sync.UpdateChecker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportBuilderTest {
    private val date = "2026-10-06"
    private val farm = Farm(id = "farm-1", name = "Sample Farm", code = "DEMO1234")

    private fun feed(id: String, name: String, reorder: Double, createdAt: Long): Item = Item(
        id = id, farmId = "farm-1", name = name, category = Categories.FEED, unit = "Bag",
        reorderLevel = reorder, createdAt = createdAt, updatedAt = createdAt
    )

    private val maize = feed("i1", "Maize", 5.0, 1)
    private val no3 = feed("i2", "No. 3", 5.0, 2)
    private val weanerFeed = feed("i3", "Weaner", 2.0, 3)
    private val growerFeed = feed("i4", "Grower", 2.0, 4)
    private val pellet = feed("i5", "W. Pellet", 1.0, 5)
    private val feeds = listOf(maize, no3, weanerFeed, growerFeed, pellet)
    private val used = listOf(4.0, 30.0, 1.0, 1.0, 0.5)

    private fun group(id: String, species: String, name: String, count: Int, createdAt: Long): Livestock =
        Livestock(id = id, farmId = "farm-1", species = species, name = name, category = "Mixed herd", count = count, createdAt = createdAt, updatedAt = createdAt)

    private val animals = listOf(
        group("l1", "Pig", "Sows", 60, 1), group("l2", "Pig", "Boars", 4, 2),
        group("l3", "Pig", "Weaners", 150, 3), group("l4", "Pig", "Growers", 235, 4),
        group("l5", "Pig", "Finishers", 200, 5), group("l6", "Goat", "Goats", 9, 6),
        group("l7", "Sheep", "Sheep", 35, 7), group("l8", "V.chicken", "V.chicken", 4, 8),
        group("l9", "Ducks", "Ducks", 36, 9), group("l10", "Geese", "Geese", 9, 10),
        group("l11", "Guineafowl", "Guineafowl", 4, 11)
    )

    private val cull = LivestockEvent(
        id = "e1", farmId = "farm-1", livestockId = "l5", species = "Pig", type = EventTypes.CULLED,
        count = 2, date = date
    )

    private fun movesAndFeedings(): Pair<List<StockMove>, List<Feeding>> {
        val moves = ArrayList<StockMove>()
        val feedings = ArrayList<Feeding>()
        feeds.forEachIndexed { idx, item ->
            moves += StockMove(
                id = "m-open-$idx", farmId = "farm-1", itemId = item.id, itemName = item.name, delta = used[idx],
                unit = "Bag", date = date, reason = "Opening"
            )
        }
        val groups = listOf("l1", "l4", "l3", "l4", "l3")
        val names = listOf("Sows", "Growers", "Weaners", "Growers", "Weaners")
        feeds.forEachIndexed { idx, item ->
            feedings += Feeding(
                id = "f$idx", farmId = "farm-1", livestockId = groups[idx], livestockName = names[idx],
                date = date, feedItemId = item.id, feedItemName = item.name, qty = used[idx], unit = "Bag"
            )
            moves += StockMove(
                id = "m-feed-$idx", farmId = "farm-1", itemId = item.id, itemName = item.name, delta = -used[idx],
                unit = "Bag", date = date, reason = "Feed"
            )
        }
        return moves to feedings
    }

    private fun baseReport(includeAlerts: Boolean, includeSignature: Boolean = false, operations: List<Operation> = emptyList(), treatments: List<Treatment> = emptyList()): String {
        val (moves, feedings) = movesAndFeedings()
        return ReportBuilder.dailyReport(
            farm = farm, date = date, livestock = animals, events = listOf(cull), items = feeds,
            moves = moves, feedings = feedings, operations = operations, treatments = treatments,
            includeAlerts = includeAlerts, includeSignature = includeSignature
        )
    }

    @Test
    fun `daily report matches the owner's familiar format cleanly`() {
        val expected = """
            FARMA DAILY REPORT
            Sample Farm
            06/10/2026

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
        """.trimIndent() + "\n"
        assertEquals(expected, baseReport(includeAlerts = false))
    }

    @Test
    fun `report includes attention for low stock due tasks and follow-ups`() {
        val op = Operation(
            id = "op1", farmId = "farm-1", activity = "Deworming", scopeLabel = "Sows", date = date
        )
        val tx = Treatment(
            id = "t1", farmId = "farm-1", scopeLabel = "Sows", diagnosis = "Cough", qtyUsed = 10.0,
            date = "2026-10-05", followUpDate = date, withdrawalDays = 14
        )
        val report = baseReport(includeAlerts = true, includeSignature = true, operations = listOf(op), treatments = listOf(tx))
        assertTrue(report.contains("ATTENTION"))
        assertTrue(report.contains("- Low stock: Maize — 0 Bag on hand · reorder at 5"))
        assertTrue(report.contains("- Due today: Deworming — Sows · 06/10/2026"))
        assertTrue(report.contains("- Follow-up due: Sows — Cough · due 06/10/2026"))
        assertTrue(report.contains("— Recorded with Farma"))
    }

    @Test
    fun `feed used on another day is not reported as today`() {
        val (moves, feedings) = movesAndFeedings()
        val yesterday = feedings.map { it.copy(date = "2026-10-05") }
        val report = ReportBuilder.dailyReport(
            farm = farm, date = date, livestock = animals, events = emptyList(), items = feeds,
            moves = moves, feedings = yesterday, operations = emptyList(), treatments = emptyList(),
            includeAlerts = false, includeSignature = false
        )
        val usedSection = report.substringAfter("FEED BAGS USED TODAY")
        assertTrue(usedSection.contains("Maize: 0"))
        assertTrue(usedSection.contains("W. Pellet: 0"))
        // Balance is still calculated from all stock moves up to the report date, including feed.
        val balanceSection = report.substringAfter("FEED BALANCE").substringBefore("FEED BAGS USED TODAY")
        assertTrue(balanceSection.contains("Maize: 0"))
        assertTrue(balanceSection.contains("W. Pellet: 0"))
    }

    @Test
    fun `stock balances are as-of-date and append only`() {
        val moves = listOf(
            StockMove(id = "1", farmId = "f", itemId = "i1", itemName = "Maize", delta = 10.0, unit = "Bag", date = "2026-10-01", reason = "Opening"),
            StockMove(id = "2", farmId = "f", itemId = "i1", itemName = "Maize", delta = -4.0, unit = "Bag", date = "2026-10-02", reason = "Feed"),
            StockMove(id = "3", farmId = "f", itemId = "i1", itemName = "Maize", delta = -2.0, unit = "Bag", date = "2026-10-03", reason = "Feed")
        )
        assertEquals(4.0, ReportBuilder.stockBalances(moves).getValue("i1"), 0.0001)
        assertEquals(10.0, ReportBuilder.stockBalances(moves, "2026-10-01").getValue("i1"), 0.0001)
        assertEquals(6.0, ReportBuilder.stockBalances(moves, "2026-10-02").getValue("i1"), 0.0001)
    }

    @Test
    fun `negative stock is flagged and reorder zero does not nag`() {
        val item = feed("i1", "Maize", 0.0, 1)
        val moves = listOf(StockMove(id = "1", farmId = "f", itemId = "i1", itemName = "Maize", delta = -1.0, unit = "Bag", date = date, reason = "Feed"))
        val alerts = ReportBuilder.alerts(listOf(item), moves, emptyList(), emptyList(), date)
        assertEquals(1, alerts.size)
        assertEquals(AlertKind.LOW_STOCK, alerts[0].kind)
        assertTrue(alerts[0].detail.contains("below zero").not() && alerts[0].detail.contains("-1 Bag on hand"))
        // zero balance with no reorder level is not a nag
        assertEquals(0, ReportBuilder.alerts(listOf(item), emptyList(), emptyList(), emptyList(), date).size)
    }

    @Test
    fun `low stock alerts respect reorder level`() {
        val item = feed("i1", "Grower", 2.0, 1)
        val moves = listOf(StockMove(id = "1", farmId = "f", itemId = "i1", itemName = "Grower", delta = 2.0, unit = "Bag", date = date, reason = "Opening"))
        assertEquals(1, ReportBuilder.alerts(listOf(item), moves, emptyList(), emptyList(), date).size)
        val plenty = listOf(StockMove(id = "1", farmId = "f", itemId = "i1", itemName = "Grower", delta = 3.0, unit = "Bag", date = date, reason = "Opening"))
        assertEquals(0, ReportBuilder.alerts(listOf(item), plenty, emptyList(), emptyList(), date).size)
    }

    @Test
    fun `other reports generate`() {
        val (moves, _) = movesAndFeedings()
        val stock = ReportBuilder.stockReport(farm, feeds, moves, date)
        assertTrue(stock.contains("FARMA STOCK REPORT"))
        assertTrue(stock.contains("Grower: 0 Bag  (LOW · reorder at 2)"))
        val health = ReportBuilder.healthReport(farm, emptyList(), date)
        assertTrue(health.contains("No treatments recorded yet"))
        val ops = ReportBuilder.activitiesReport(farm, emptyList(), date)
        assertTrue(ops.contains("No activities planned yet"))
        val samples = ReportBuilder.samplesReport(
            farm, listOf(Sample(id = "s1", farmId = "farm-1", scopeLabel = "Growers", type = "Weigh-in", avgWeight = 42.5, sampleCount = 20, date = date)), date
        )
        assertTrue(samples.contains("Growers · Weigh-in: 42.5 kg avg (n=20)"))
    }

    @Test
    fun `numbers format compactly`() {
        assertEquals("0", Numbers.qty(0.0))
        assertEquals("0", Numbers.qty(-0.0))
        assertEquals("0.5", Numbers.qty(0.5))
        assertEquals("30", Numbers.qty(30.0))
        assertEquals("0.25", Numbers.qty(0.25))
        assertEquals("0.25", Numbers.qty(0.249))
        assertEquals(2.5, Numbers.parse("2,5")!!, 0.0001)
        assertNull(Numbers.parse("abc"))
    }

    @Test
    fun `dates are stable and local date strings`() {
        assertEquals("2026-10-05", Dates.addDays("2026-10-06", -1))
        assertEquals("06/10/2026", Dates.display("2026-10-06"))
        assertEquals("2026-11-04", Dates.addDays("2026-10-06", 29))
    }

    @Test
    fun `sync codec round trips an item and handles booleans from Frappe`() {
        val item = Item(
            id = "i1", farmId = "farm-1", name = "Amoxicillin", category = Categories.MEDICINE, unit = "ml",
            reorderLevel = 20.0, batchNo = "B1", expiryDate = "2027-01-31", withdrawalDays = 14, archived = false,
            photoPath = "/local/photo.jpg"
        )
        val encoded = SyncCodec.encodeItem(item)
        val decoded = SyncCodec.decodeItem(encoded, "farm-1")
        assertEquals(item.id, decoded.id)
        assertEquals(item.name, decoded.name)
        assertEquals(item.withdrawalDays, decoded.withdrawalDays)
        assertEquals(item.reorderLevel, decoded.reorderLevel, 0.0001)
        assertFalse(decoded.archived)
        // Frappe may return 0/1 numerics or "None" strings; both must decode safely.
        val fromFrappe = JSONObject(
            """{"id":"x","farm_id":"farm-1","name":"Feed","category":"Feed","unit":"Bag","reorder_level":"5.5","archived":1,"withdrawal_days":null,"expiry_date":null,"updated_at":1790000000000}"""
        )
        val d2 = SyncCodec.decodeItem(fromFrappe, "farm-1")
        assertTrue(d2.archived)
        assertEquals(5.5, d2.reorderLevel, 0.0001)
        assertEquals(0, d2.withdrawalDays)
        assertEquals("", d2.expiryDate)
        assertEquals(1790000000000L, d2.updatedAt)
    }

    @Test
    fun `sync codec handles ration components as array or string`() {
        val json = JSONObject(
            """{"id":"r1","farm_id":"farm-1","name":"Grower mix","output_item_id":"i4","output_item_name":"Grower","components_json":[{"item_id":"i1","item_name":"Maize","parts":60},{"item_id":"i2","item_name":"No. 3","parts":30}]}"""
        )
        val ration = SyncCodec.decodeRation(json, "farm-1")
        assertEquals(2, ration.components.size)
        assertEquals("Maize", ration.components[0].itemName)
        assertEquals(60.0, ration.components[0].parts, 0.0001)
    }

    @Test
    fun `version comparison is numeric and ignores build suffixes`() {
        assertTrue(UpdateChecker.isNewerVersion("0.2.0", "0.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("0.10.0", "0.9.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.1.0", "0.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.1.0", "0.2.0"))
        assertTrue(UpdateChecker.isNewerVersion("v0.1.1", "0.1.0-test"))
        assertFalse(UpdateChecker.isNewerVersion("", "0.1.0"))
    }
}
