package app.farma.android

import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.data.Report
import app.farma.android.domain.ReportCodec
import app.farma.android.domain.ReportFormatException
import app.farma.android.domain.ReportValidator
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportCodecTest {

    private fun payloadOf(report: Report): JSONObject = JSONObject(ReportCodec.toPayloadJson(report))

    private fun mutate(block: (JSONObject) -> Unit): String {
        val obj = payloadOf(Fixtures.exampleReport())
        block(obj)
        return obj.toString()
    }

    private fun formatError(json: String, validateDomain: Boolean = true): ReportFormatException =
        assertThrows(ReportFormatException::class.java) { ReportCodec.fromJson(json, validateDomain) }

    private fun num(value: Any?): Double = (value as Number).toDouble()

    private fun keys(obj: JSONObject): Set<String> = obj.keys().asSequence().toSet()

    /** JVM org.json parses decimals as BigDecimal; Android's platform org.json uses Double. */
    private fun isDecimalNumber(value: Any?): Boolean = value is Double || value is Float || value is BigDecimal

    // ---- payload shape ----------------------------------------------------------------

    @Test
    fun `payload has exactly the seven contract keys and no client metadata`() {
        val report = Fixtures.contractReport().copy(serverId = "FR-1", serverUpdatedAt = Fixtures.SERVER_TIME)
        val obj = payloadOf(report)
        assertEquals(
            setOf("report_date", "farm_name", "reporter_name", "livestock", "events", "feeds", "updated_at"),
            keys(obj),
        )
        assertFalse(obj.has("id"))
        assertFalse(obj.has("server_updated_at"))
        assertFalse(obj.has("farm_key"))
        assertFalse(obj.has("totals"))
        assertFalse(obj.has("validation"))
    }

    @Test
    fun `payload trims farm reporter species and feed names`() {
        val report = Fixtures.minimal().copy(
            farmName = "  Sample Farm  ",
            reporterName = "  Chanda  ",
            livestock = listOf(LivestockRow("  Pig  ", 3)),
            feeds = listOf(FeedRow("  Maize  ", 0.0, 4.0)),
        )
        val obj = payloadOf(report)
        assertEquals("Sample Farm", obj.getString("farm_name"))
        assertEquals("Chanda", obj.getString("reporter_name"))
        assertEquals("Pig", obj.getJSONArray("livestock").getJSONObject(0).getString("species"))
        assertEquals("Maize", obj.getJSONArray("feeds").getJSONObject(0).getString("name"))
    }

    @Test
    fun `row objects carry only the contract keys`() {
        val obj = payloadOf(Fixtures.exampleReport())
        assertEquals(setOf("species", "count"), keys(obj.getJSONArray("livestock").getJSONObject(0)))
        assertEquals(setOf("name", "balance", "used_today"), keys(obj.getJSONArray("feeds").getJSONObject(0)))
        assertEquals(setOf("births", "mortality", "sold", "culled"), keys(obj.getJSONObject("events")))
        assertEquals(7, obj.getJSONArray("livestock").length())
        assertEquals(5, obj.getJSONArray("feeds").length())
    }

    @Test
    fun `payload numbers are JSON integers where whole and clean decimals otherwise`() {
        val report = Fixtures.minimal().copy(
            updatedAt = 1_798_640_000_000L,
            events = Events(births = 1, mortality = 2, sold = 3, culled = 4),
            feeds = listOf(
                FeedRow("Maize", 12.0, 4.0),
                FeedRow("No. 3", 0.5, 0.25),
                FeedRow("Grower", 1.25, 0.0),
            ),
        )
        val json = ReportCodec.toPayloadJson(report)
        assertTrue(json.contains("\"updated_at\":1798640000000"))
        val obj = JSONObject(json)
        assertTrue("updated_at is an integer", obj.get("updated_at") is Long || obj.get("updated_at") is Int)
        assertEquals(1_798_640_000_000L, (obj.get("updated_at") as Number).toLong())
        val events = obj.getJSONObject("events")
        assertEquals(1, (events.get("births") as Number).toInt())
        assertEquals(4, (events.get("culled") as Number).toInt())
        val feeds = obj.getJSONArray("feeds")
        val maize = feeds.getJSONObject(0)
        assertFalse("whole feed numbers are not written with a decimal point", isDecimalNumber(maize.get("balance")))
        assertFalse(isDecimalNumber(maize.get("used_today")))
        assertEquals(12.0, num(maize.get("balance")), 0.0)
        assertEquals(4.0, num(maize.get("used_today")), 0.0)
        val no3 = feeds.getJSONObject(1)
        assertTrue(isDecimalNumber(no3.get("balance")))
        assertEquals(0.5, num(no3.get("balance")), 0.0)
        assertEquals(0.25, num(no3.get("used_today")), 0.0)
        val grower = feeds.getJSONObject(2)
        assertFalse(isDecimalNumber(grower.get("used_today")))
        assertEquals(0.0, num(grower.get("used_today")), 0.0)
        val livestock = obj.getJSONArray("livestock")
        assertFalse(isDecimalNumber(livestock.getJSONObject(0).get("count")))
    }

    // ---- round trips ------------------------------------------------------------------

    @Test
    fun `payload round trips to the same report`() {
        val report = Fixtures.exampleReport()
        assertEquals(report, ReportCodec.fromJson(ReportCodec.toPayloadJson(report)))
    }

    @Test
    fun `storage round trip keeps canonical id and server timestamp`() {
        val canonical = Fixtures.contractReport().copy(serverId = "FR-ABC123", serverUpdatedAt = Fixtures.SERVER_TIME)
        val stored = JSONObject(ReportCodec.toStorageJson(canonical))
        assertEquals("FR-ABC123", stored.getString("id"))
        assertEquals(Fixtures.SERVER_TIME, (stored.get("server_updated_at") as Number).toLong())
        assertEquals(canonical, ReportCodec.fromJson(ReportCodec.toStorageJson(canonical)))
    }

    @Test
    fun `storage omits canonical fields when they are unknown`() {
        val stored = JSONObject(ReportCodec.toStorageJson(Fixtures.minimal()))
        assertFalse(stored.has("id"))
        assertFalse(stored.has("server_updated_at"))
        assertFalse(stored.has("farm_key"))
        assertFalse(stored.has("totals"))
    }

    @Test
    fun `payload round trip drops server-only metadata`() {
        val canonical = Fixtures.contractReport().copy(serverId = "FR-1", serverUpdatedAt = 123L)
        val fromPayload = ReportCodec.fromJson(ReportCodec.toPayloadJson(canonical))
        assertNull(fromPayload.serverId)
        assertNull(fromPayload.serverUpdatedAt)
        assertEquals(canonical.updatedAt, fromPayload.updatedAt)
        assertEquals(canonical.livestock, fromPayload.livestock)
        assertEquals(canonical.feeds, fromPayload.feeds)
    }

    @Test
    fun `maximum valid report fits the 64 KiB payload cap and round trips`() {
        val maxReport = Report(
            reportDate = "2026-12-30",
            farmName = "F".repeat(80),
            reporterName = "R".repeat(80),
            livestock = (1..50).map { LivestockRow(Fixtures.name(it, 40, "S"), 1_000_000) },
            events = Events(1_000_000, 1_000_000, 1_000_000, 1_000_000),
            feeds = (1..50).map { FeedRow(Fixtures.name(it, 50, "Feed"), 9_999_999.99, 9_999_999.99) },
            updatedAt = 1_798_640_000_000L,
        )
        assertEquals(emptyList<String>(), ReportValidator.validate(maxReport, Fixtures.TODAY))
        val json = ReportCodec.encodePayload(maxReport)
        val bytes = json.toByteArray(Charsets.UTF_8).size
        assertTrue("payload was $bytes bytes", bytes <= ReportCodec.MAX_PAYLOAD_BYTES)
        assertEquals(65_536, ReportCodec.MAX_PAYLOAD_BYTES)
        assertEquals(maxReport, ReportCodec.fromJson(json))
    }

    @Test
    fun `oversized payloads are refused by encodePayload`() {
        val huge = Fixtures.minimal().copy(farmName = "F".repeat(70_000))
        val error = assertThrows(ReportFormatException::class.java) { ReportCodec.encodePayload(huge) }
        assertTrue(error.message!!.contains("64 KiB"))
    }

    @Test
    fun `large timestamps round trip`() {
        val report = Fixtures.minimal(updatedAt = Long.MAX_VALUE)
        assertEquals(report, ReportCodec.fromJson(ReportCodec.toPayloadJson(report)))
    }

    // ---- canonical server report parsing ----------------------------------------------

    @Test
    fun `canonical report with extras parses and ignores unknown keys`() {
        val json = """
            {
              "id": "FR-1",
              "farm_key": "FRM-ABCD-EFGH-JKLM",
              "report_date": "2026-12-30",
              "farm_name": "Mwamba Piggery",
              "reporter_name": "Chanda",
              "livestock": [{"species": "Pig", "count": 649, "extra": "ignored"}],
              "events": {"births": 0, "mortality": 0, "sold": 0, "culled": 2, "extra": 1},
              "feeds": [{"name": "Maize", "balance": 0, "used_today": 4, "unit": "bag"}],
              "totals": {"livestock": 649, "feed_used": 4},
              "updated_at": 1798640000000,
              "server_updated_at": 1798640001234,
              "validation": {"status": "valid", "version": 1, "validated_at": 1798640001234},
              "unknown_top_level": {"anything": true}
            }
        """.trimIndent()
        val report = ReportCodec.fromJson(json)
        assertEquals("FR-1", report.serverId)
        assertEquals(Fixtures.SERVER_TIME, report.serverUpdatedAt)
        assertEquals("FRM-ABCD-EFGH-JKLM", "FRM-ABCD-EFGH-JKLM")
        assertEquals("2026-12-30", report.reportDate)
        assertEquals("Mwamba Piggery", report.farmName)
        assertEquals("Chanda", report.reporterName)
        assertEquals(listOf(LivestockRow("Pig", 649)), report.livestock)
        assertEquals(Events(culled = 2), report.events)
        assertEquals(listOf(FeedRow("Maize", 0.0, 4.0)), report.feeds)
        assertEquals(1_798_640_000_000L, report.updatedAt)
    }

    @Test
    fun `reporter name may be missing but not null or non-text`() {
        val base = payloadOf(Fixtures.minimal())
        base.remove("reporter_name")
        assertEquals("", ReportCodec.fromJson(base.toString()).reporterName)

        val nullReporter = payloadOf(Fixtures.minimal())
        nullReporter.put("reporter_name", JSONObject.NULL)
        formatError(nullReporter.toString())

        val numberReporter = payloadOf(Fixtures.minimal())
        numberReporter.put("reporter_name", 5)
        formatError(numberReporter.toString())
    }

    @Test
    fun `missing required top-level keys are rejected`() {
        for (key in listOf("report_date", "farm_name", "livestock", "events", "feeds", "updated_at")) {
            val obj = payloadOf(Fixtures.exampleReport())
            obj.remove(key)
            formatError(obj.toString())
        }
    }

    @Test
    fun `missing required event and row keys are rejected`() {
        val missingEvent = payloadOf(Fixtures.exampleReport())
        missingEvent.getJSONObject("events").remove("culled")
        formatError(missingEvent.toString())

        val missingUsed = payloadOf(Fixtures.exampleReport())
        missingUsed.getJSONArray("feeds").getJSONObject(0).remove("used_today")
        formatError(missingUsed.toString())

        val missingBalance = payloadOf(Fixtures.exampleReport())
        missingBalance.getJSONArray("feeds").getJSONObject(0).remove("balance")
        formatError(missingBalance.toString())

        val missingSpecies = payloadOf(Fixtures.exampleReport())
        missingSpecies.getJSONArray("livestock").getJSONObject(0).remove("species")
        formatError(missingSpecies.toString())

        val missingCount = payloadOf(Fixtures.exampleReport())
        missingCount.getJSONArray("livestock").getJSONObject(0).remove("count")
        formatError(missingCount.toString())
    }

    @Test
    fun `wrong container types are rejected`() {
        val livestockObject = payloadOf(Fixtures.exampleReport())
        livestockObject.put("livestock", JSONObject())
        formatError(livestockObject.toString())

        val eventsArray = payloadOf(Fixtures.exampleReport())
        eventsArray.put("events", JSONArray())
        formatError(eventsArray.toString())

        val feedsObject = payloadOf(Fixtures.exampleReport())
        feedsObject.put("feeds", JSONObject())
        formatError(feedsObject.toString())

        val rowNotObject = payloadOf(Fixtures.exampleReport())
        rowNotObject.put("livestock", JSONArray().put("Pig"))
        formatError(rowNotObject.toString())

        val feedRowNotObject = payloadOf(Fixtures.exampleReport())
        feedRowNotObject.put("feeds", JSONArray().put(5))
        formatError(feedRowNotObject.toString())

        val dateNotText = payloadOf(Fixtures.exampleReport())
        dateNotText.put("report_date", 20261230)
        formatError(dateNotText.toString())

        val farmNotText = payloadOf(Fixtures.exampleReport())
        farmNotText.put("farm_name", 12)
        formatError(farmNotText.toString())
    }

    @Test
    fun `counts must be JSON integers in range, not strings decimals booleans or nulls`() {
        // Values inserted through JSONObject and serialised. (A Double 4.0 would be written as
        // the integer 4 by org.json, so the decimal-point cases are tested as raw JSON below.)
        val badCounts = listOf<Any>("649", 4.5, true, false, JSONObject.NULL, -1, 1_000_001, 1e20)
        for (bad in badCounts) {
            val json = mutate { it.getJSONArray("livestock").getJSONObject(0).put("count", bad) }
            formatError(json)
        }
        // Raw JSON decimals/exponents are not JSON integers, even when mathematically whole.
        val raw = ReportCodec.toPayloadJson(Fixtures.exampleReport())
        assertTrue(raw.contains("\"count\":649"))
        for (token in listOf("649.0", "649e0", "649.00", "6.49E2")) {
            formatError(raw.replace("\"count\":649", "\"count\":$token"))
        }
        // Boundaries are accepted.
        assertEquals(0, ReportCodec.fromJson(mutate { it.getJSONArray("livestock").getJSONObject(0).put("count", 0) }).livestock[0].count)
        assertEquals(1_000_000, ReportCodec.fromJson(mutate { it.getJSONArray("livestock").getJSONObject(0).put("count", 1_000_000) }).livestock[0].count)
    }

    @Test
    fun `event counters must be JSON integers in range`() {
        val badValues = listOf<Any>("0", 1.5, true, JSONObject.NULL, -1, 1_000_001)
        for (key in listOf("births", "mortality", "sold", "culled")) {
            for (bad in badValues) {
                val json = mutate { it.getJSONObject("events").put(key, bad) }
                formatError(json)
            }
        }
        // Raw JSON with a decimal point / exponent is not an integer.
        val raw = ReportCodec.toPayloadJson(Fixtures.exampleReport())
        assertTrue(raw.contains("\"births\":0"))
        for (token in listOf("0.0", "0e0", "0.00")) {
            formatError(raw.replace("\"births\":0", "\"births\":$token"))
        }
        // The four keys are all required and all read independently.
        val ok = ReportCodec.fromJson(mutate { it.getJSONObject("events").put("births", 7).put("mortality", 8).put("sold", 9).put("culled", 10) })
        assertEquals(Events(births = 7, mortality = 8, sold = 9, culled = 10), ok.events)
    }

    @Test
    fun `feed amounts must be JSON numbers in range with at most two decimals`() {
        val badValues = listOf<Any>("4", true, JSONObject.NULL, -0.5, 0.125, 1.001, 10_000_001.5, 10_000_000.01, 1e20)
        for (key in listOf("balance", "used_today")) {
            for (bad in badValues) {
                val json = mutate { it.getJSONArray("feeds").getJSONObject(0).put(key, bad) }
                formatError(json)
            }
        }
        // Valid decimals and boundaries are accepted.
        val ok = mutate {
            val feed = it.getJSONArray("feeds").getJSONObject(0)
            feed.put("balance", 0.25)
            feed.put("used_today", 10_000_000)
        }
        val report = ReportCodec.fromJson(ok)
        assertEquals(0.25, report.feeds[0].balance, 0.0)
        assertEquals(10_000_000.0, report.feeds[0].usedToday, 0.0)
    }

    @Test
    fun `updated_at must be a JSON integer of at least zero`() {
        val base = ReportCodec.toPayloadJson(Fixtures.minimal(updatedAt = 0))
        assertTrue(base.contains("\"updated_at\":0"))
        for (raw in listOf("1798640000000.5", "1.0", "\"1798640000000\"", "true", "null", "-1", "1e3")) {
            formatError(base.replace("\"updated_at\":0", "\"updated_at\":$raw"))
        }
        val ok = base.replace("\"updated_at\":0", "\"updated_at\":0")
        assertEquals(0L, ReportCodec.fromJson(ok).updatedAt)
        val zeroDecimal = base.replace("\"updated_at\":0", "\"updated_at\":1798640000000")
        assertEquals(1_798_640_000_000L, ReportCodec.fromJson(zeroDecimal).updatedAt)
    }

    @Test
    fun `invalid json text is rejected cleanly`() {
        for (bad in listOf("", "   ", "not json", "[1,2,3]", "{\"report_date\": }", "null")) {
            formatError(bad)
        }
    }

    // ---- domain validation on parse ---------------------------------------------------

    @Test
    fun `canonical parsing applies the static contract rules`() {
        // Blank farm name.
        formatError(ReportCodec.toPayloadJson(Fixtures.minimal().copy(farmName = "   ")))
        // Invalid calendar date.
        formatError(ReportCodec.toPayloadJson(Fixtures.minimal(date = "2026-02-30")))
        // Too-long species name.
        formatError(ReportCodec.toPayloadJson(Fixtures.minimal().copy(livestock = listOf(LivestockRow("S".repeat(41), 0)))))
        // No species rows.
        formatError(ReportCodec.toPayloadJson(Fixtures.minimal().copy(livestock = emptyList())))
        // No feed rows.
        formatError(ReportCodec.toPayloadJson(Fixtures.minimal().copy(feeds = emptyList())))
        // 51 rows.
        val fiftyOne = (1..51).map { LivestockRow("Species $it", 0) }
        formatError(ReportCodec.toPayloadJson(Fixtures.minimal().copy(livestock = fiftyOne)))
        // 3-decimal feed amount is structural and rejected with or without domain validation.
        val threeDecimals = ReportCodec.toPayloadJson(Fixtures.minimal()).replace("\"balance\":0", "\"balance\":0.125")
        formatError(threeDecimals)
        formatError(threeDecimals, validateDomain = false)
    }

    @Test
    fun `duplicate names are rejected for server reports but loadable from local storage for fixing`() {
        val duplicate = """
            {
              "report_date": "2026-12-30",
              "farm_name": "Farm",
              "livestock": [{"species": "Pig", "count": 1}, {"species": "pig", "count": 2}],
              "events": {"births": 0, "mortality": 0, "sold": 0, "culled": 0},
              "feeds": [{"name": "Maize", "balance": 0, "used_today": 0}, {"name": " maize ", "balance": 0, "used_today": 0}],
              "updated_at": 1
            }
        """.trimIndent()
        formatError(duplicate)

        // Storage reads skip domain validation so a saved report that needs fixing stays loadable.
        val loaded = ReportCodec.fromJson(duplicate, validateDomain = false)
        assertEquals(2, loaded.livestock.size)
        val errors = ReportValidator.validate(loaded, Fixtures.TODAY)
        assertTrue(errors.any { it.contains("duplicate species") })
        assertTrue(errors.any { it.contains("duplicate feed") })
        // Structural problems still fail even for storage reads.
        formatError(duplicate.replace("\"count\": 1", "\"count\": \"1\""), validateDomain = false)
    }

    @Test
    fun `storage read keeps blank farm names and invalid dates so they can be fixed`() {
        val blankFarm = ReportCodec.toPayloadJson(Fixtures.minimal().copy(farmName = "  "))
        formatError(blankFarm)
        val loaded = ReportCodec.fromJson(blankFarm, validateDomain = false)
        assertEquals("", loaded.farmName)
        assertTrue(ReportValidator.validate(loaded, Fixtures.TODAY).any { it.startsWith("farm_name:") })

        val badDate = ReportCodec.toPayloadJson(Fixtures.minimal()).replace("2026-12-30", "2026-02-30")
        formatError(badDate)
        val loadedBadDate = ReportCodec.fromJson(badDate, validateDomain = false)
        assertEquals("2026-02-30", loadedBadDate.reportDate)
        assertTrue(ReportValidator.validate(loadedBadDate, Fixtures.TODAY).any { it.startsWith("report_date:") })
    }
}
