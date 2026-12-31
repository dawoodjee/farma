package app.farma.android.domain

import app.farma.android.data.EventKind
import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.data.MAX_COUNT
import app.farma.android.data.Report
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger

/** The report JSON is malformed or fails the contract's structural rules. */
class ReportFormatException(message: String) : Exception(message)

/**
 * JSON codec for the report payload in docs/REPORT_SYNC_CONTRACT.md.
 *
 * `toPayloadJson` is exactly what `daily_report_save` sends (7 keys, trimmed names, clean
 * numbers). `toStorageJson` adds the canonical `id` / `server_updated_at` for the local DB.
 * `fromJson` parses both canonical reports from the server and our stored rows; it is
 * strict about JSON types (whole numbers for counts/events/updated_at, finite JSON numbers
 * for feed amounts, no booleans/strings/nulls where numbers are required) and, unless
 * [validateDomain] is false for local storage reads, applies the full static validation.
 */
object ReportCodec {
    const val MAX_PAYLOAD_BYTES = 64 * 1024

    /** Serialises the outbound payload and enforces the contract's 64 KiB cap. */
    fun encodePayload(report: Report): String {
        val json = toPayloadJson(report)
        if (json.toByteArray(Charsets.UTF_8).size > MAX_PAYLOAD_BYTES) {
            throw ReportFormatException("report: JSON payload is too large (max 64 KiB)")
        }
        return json
    }

    fun toPayloadJson(report: Report): String {
        val root = JSONObject()
        root.put("report_date", report.reportDate)
        root.put("farm_name", report.farmName.trim())
        root.put("reporter_name", report.reporterName.trim())
        root.put("livestock", JSONArray().apply {
            report.livestock.forEach { row ->
                put(JSONObject().apply {
                    put("species", row.species.trim())
                    put("count", row.count)
                })
            }
        })
        root.put("events", JSONObject().apply {
            put(EventKind.BIRTHS.payloadKey, report.events.births)
            put(EventKind.MORTALITY.payloadKey, report.events.mortality)
            put(EventKind.SOLD.payloadKey, report.events.sold)
            put(EventKind.CULLED.payloadKey, report.events.culled)
        })
        root.put("feeds", JSONArray().apply {
            report.feeds.forEach { row ->
                put(JSONObject().apply {
                    put("name", row.name.trim())
                    putQty(this, "balance", row.balance)
                    putQty(this, "used_today", row.usedToday)
                })
            }
        })
        root.put("updated_at", report.updatedAt)
        return root.toString()
    }

    fun toStorageJson(report: Report): String {
        val root = JSONObject(toPayloadJson(report))
        report.serverId?.let { root.put("id", it) }
        report.serverUpdatedAt?.let { root.put("server_updated_at", it) }
        return root.toString()
    }

    /**
     * Parses a payload or canonical report. With [validateDomain] the static contract rules
     * (row counts, lengths, uniqueness, ranges, date format) must also pass; storage reads
     * pass false so a locally saved report that needs fixing is still loadable and editable.
     */
    fun fromJson(text: String, validateDomain: Boolean = true): Report {
        if (text.isBlank()) throw ReportFormatException("The report is empty.")
        val root = try {
            JSONObject(text)
        } catch (_: Exception) {
            throw ReportFormatException("The report is not valid JSON.")
        }
        val report = try {
            parse(root)
        } catch (e: ReportFormatException) {
            throw e
        } catch (_: Exception) {
            throw ReportFormatException("The report is not valid JSON.")
        }
        if (validateDomain) {
            val errors = ReportValidator.validateStatic(report)
            if (errors.isNotEmpty()) throw ReportFormatException(errors.joinToString("; "))
        }
        return report
    }

    // ---- writing helpers -------------------------------------------------------------

    private fun putQty(target: JSONObject, key: String, value: Double) {
        val rounded = Numbers.round2(value)
        val isWhole = rounded == Math.rint(rounded) && kotlin.math.abs(rounded) <= 9_007_199_254_740_992.0
        if (isWhole) target.put(key, rounded.toLong()) else target.put(key, rounded)
    }

    // ---- parsing helpers -------------------------------------------------------------

    private fun parse(root: JSONObject): Report {
        val date = requiredString(root, "report_date")
        val farmName = requiredString(root, "farm_name")
        val reporterName = when {
            !root.has("reporter_name") -> ""
            root.isNull("reporter_name") -> throw ReportFormatException("reporter_name: must be text")
            else -> requiredString(root, "reporter_name")
        }
        val updatedAt = requiredWhole(root, "updated_at", "updated_at")
        if (updatedAt < 0) throw ReportFormatException("updated_at: must be a non-negative whole number")

        val livestock = ArrayList<LivestockRow>()
        val livestockJson = root.opt("livestock")
        if (livestockJson !is JSONArray) throw ReportFormatException("livestock: must be a list")
        for (i in 0 until livestockJson.length()) {
            val row = livestockJson.opt(i) as? JSONObject
                ?: throw ReportFormatException("livestock[$i]: must be an object")
            val species = requiredString(row, "species", "livestock[$i].species")
            val count = requiredCount(row, "count", "livestock[$i].count")
            livestock += LivestockRow(species, count)
        }

        val eventsJson = root.opt("events")
        if (eventsJson !is JSONObject) throw ReportFormatException("events: must be an object")
        val births = requiredCount(eventsJson, EventKind.BIRTHS.payloadKey, "events.${EventKind.BIRTHS.payloadKey}")
        val mortality = requiredCount(eventsJson, EventKind.MORTALITY.payloadKey, "events.${EventKind.MORTALITY.payloadKey}")
        val sold = requiredCount(eventsJson, EventKind.SOLD.payloadKey, "events.${EventKind.SOLD.payloadKey}")
        val culled = requiredCount(eventsJson, EventKind.CULLED.payloadKey, "events.${EventKind.CULLED.payloadKey}")

        val feeds = ArrayList<FeedRow>()
        val feedsJson = root.opt("feeds")
        if (feedsJson !is JSONArray) throw ReportFormatException("feeds: must be a list")
        for (i in 0 until feedsJson.length()) {
            val row = feedsJson.opt(i) as? JSONObject
                ?: throw ReportFormatException("feeds[$i]: must be an object")
            val name = requiredString(row, "name", "feeds[$i].name")
            val balance = requiredQty(row, "balance", "feeds[$i].balance")
            val used = requiredQty(row, "used_today", "feeds[$i].used_today")
            feeds += FeedRow(name, balance, used)
        }

        val serverId = optionalString(root, "id")
        val serverUpdatedAt = optionalWhole(root, "server_updated_at", "server_updated_at")
        if (serverUpdatedAt != null && serverUpdatedAt < 0) {
            throw ReportFormatException("server_updated_at: must be a non-negative whole number")
        }

        return Report(
            reportDate = date,
            farmName = farmName,
            reporterName = reporterName,
            livestock = livestock,
            events = Events(births = births, mortality = mortality, sold = sold, culled = culled),
            feeds = feeds,
            updatedAt = updatedAt,
            serverId = serverId,
            serverUpdatedAt = serverUpdatedAt,
        )
    }

    private fun requiredString(o: JSONObject, key: String, path: String = key): String {
        if (!o.has(key) || o.isNull(key)) throw ReportFormatException("$path: is required")
        val value = o.get(key)
        if (value !is String) throw ReportFormatException("$path: must be text")
        return value
    }

    private fun optionalString(o: JSONObject, key: String): String? {
        if (!o.has(key) || o.isNull(key)) return null
        val value = o.get(key)
        if (value !is String) throw ReportFormatException("$key: must be text")
        return value
    }

    /** Whole JSON number (no decimal point, no exponent-derived float), within Long range. */
    private fun wholeValue(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Short -> value.toLong()
        is Byte -> value.toLong()
        is BigInteger -> try {
            value.longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
        else -> null
    }

    private fun requiredWhole(o: JSONObject, key: String, path: String): Long {
        if (!o.has(key) || o.isNull(key)) throw ReportFormatException("$path: is required")
        return wholeValue(o.get(key)) ?: throw ReportFormatException("$path: must be a whole number")
    }

    private fun optionalWhole(o: JSONObject, key: String, path: String): Long? {
        if (!o.has(key) || o.isNull(key)) return null
        return wholeValue(o.get(key)) ?: throw ReportFormatException("$path: must be a whole number")
    }

    private fun requiredCount(o: JSONObject, key: String, path: String): Int {
        val value = requiredWhole(o, key, path)
        if (value < 0 || value > MAX_COUNT) {
            throw ReportFormatException("$path: must be a whole number between 0 and $MAX_COUNT")
        }
        return value.toInt()
    }

    /**
     * JSON number 0–10,000,000 with at most 2 decimal places. Booleans, strings, nulls,
     * NaN and infinities are rejected (strings/booleans/null by type, NaN/infinities by
     * the finite check; strict JSON text cannot carry NaN anyway).
     */
    private fun requiredQty(o: JSONObject, key: String, path: String): Double {
        if (!o.has(key) || o.isNull(key)) throw ReportFormatException("$path: is required")
        val value = o.get(key)
        val decimal: BigDecimal = when (value) {
            is Int -> BigDecimal.valueOf(value.toLong())
            is Long -> BigDecimal.valueOf(value)
            is Short -> BigDecimal.valueOf(value.toLong())
            is Byte -> BigDecimal.valueOf(value.toLong())
            is Float -> if (value.isFinite()) BigDecimal(value.toString()) else throw ReportFormatException("$path: must be a number")
            is Double -> if (value.isFinite()) BigDecimal(value.toString()) else throw ReportFormatException("$path: must be a number")
            is BigDecimal -> value
            is BigInteger -> BigDecimal(value)
            else -> throw ReportFormatException("$path: must be a number")
        }
        if (decimal.stripTrailingZeros().scale() > 2) {
            throw ReportFormatException("$path: must be a number between 0 and 10000000 with at most 2 decimal places")
        }
        val number = decimal.toDouble()
        if (!number.isFinite() || number < 0.0 || number > 10_000_000.0) {
            throw ReportFormatException("$path: must be a number between 0 and 10000000 with at most 2 decimal places")
        }
        return number
    }
}
