package app.farma.android.domain

import app.farma.android.data.EventKind
import app.farma.android.data.MAX_COUNT
import app.farma.android.data.MAX_FARM_NAME_LEN
import app.farma.android.data.MAX_FEED_NAME_LEN
import app.farma.android.data.MAX_FEED_ROWS
import app.farma.android.data.MAX_LIVESTOCK_ROWS
import app.farma.android.data.MAX_REPORTER_NAME_LEN
import app.farma.android.data.MAX_SPECIES_LEN
import app.farma.android.data.Report
import java.time.LocalDate
import java.util.Locale

/**
 * Client mirror of the server's validation rules (docs/REPORT_SYNC_CONTRACT.md).
 * The server stays the final authority; these errors are shown before sharing/syncing so
 * invalid data never leaves the phone.
 *
 * Error strings are prefixed with the offending path (e.g. `feeds[1].used_today: ...`),
 * like the server's validation envelope.
 */
object ReportValidator {
    private const val MAX_COUNT_TEXT = "1000000"
    private const val MAX_FEED_TEXT = "10000000"

    /** Full validation for an outbound report. [today] is the device's local date. */
    fun validate(report: Report, today: LocalDate = Dates.today()): List<String> {
        val errors = validateStatic(report).toMutableList()
        val date = Dates.parse(report.reportDate)
        // The contract allows up to 1 day after the server's UTC date; give the device
        // timezone the same one-day slack so a report near midnight is not blocked locally.
        if (date != null && date.isAfter(today.plusDays(1))) {
            errors += "report_date: cannot be more than 1 day in the future"
        }
        return errors
    }

    /** Everything except the "not more than 1 day ahead" rule (used when parsing reports). */
    fun validateStatic(report: Report): List<String> {
        val errors = ArrayList<String>()

        val date = Dates.parse(report.reportDate)
        if (date == null) {
            errors += "report_date: must be a real date in YYYY-MM-DD format"
        } else if (date.isBefore(Dates.MIN_DATE)) {
            errors += "report_date: cannot be before 2000-01-01"
        }

        if (report.updatedAt < 0) {
            errors += "updated_at: must be a non-negative whole number"
        }

        val farmName = report.farmName.trim()
        if (farmName.isEmpty()) {
            errors += "farm_name: is required"
        } else if (farmName.length > MAX_FARM_NAME_LEN) {
            errors += "farm_name: must be $MAX_FARM_NAME_LEN characters or fewer"
        }

        val reporterName = report.reporterName.trim()
        if (reporterName.length > MAX_REPORTER_NAME_LEN) {
            errors += "reporter_name: must be $MAX_REPORTER_NAME_LEN characters or fewer"
        }

        validateLivestock(report, errors)
        validateEvents(report, errors)
        validateFeeds(report, errors)
        return errors
    }

    private fun validateLivestock(report: Report, errors: MutableList<String>) {
        if (report.livestock.isEmpty()) {
            errors += "livestock: at least one species row is required"
        }
        if (report.livestock.size > MAX_LIVESTOCK_ROWS) {
            errors += "livestock: at most $MAX_LIVESTOCK_ROWS species rows are allowed"
        }
        val seen = HashSet<String>()
        report.livestock.forEachIndexed { i, row ->
            val name = row.species.trim()
            if (name.isEmpty()) {
                errors += "livestock[$i].species: is required"
            } else {
                if (name.length > MAX_SPECIES_LEN) {
                    errors += "livestock[$i].species: must be $MAX_SPECIES_LEN characters or fewer"
                }
                if (!seen.add(name.lowercase(Locale.ROOT))) {
                    errors += "livestock[$i].species: duplicate species \"$name\" (names must be unique, ignoring case)"
                }
            }
            if (row.count !in 0..MAX_COUNT) {
                errors += "livestock[$i].count: must be a whole number between 0 and $MAX_COUNT_TEXT"
            }
        }
    }

    private fun validateEvents(report: Report, errors: MutableList<String>) {
        for (kind in EventKind.entries) {
            val value = report.events.get(kind)
            if (value !in 0..MAX_COUNT) {
                errors += "events.${kind.payloadKey}: must be a whole number between 0 and $MAX_COUNT_TEXT"
            }
        }
    }

    private fun validateFeeds(report: Report, errors: MutableList<String>) {
        if (report.feeds.isEmpty()) {
            errors += "feeds: at least one feed row is required"
        }
        if (report.feeds.size > MAX_FEED_ROWS) {
            errors += "feeds: at most $MAX_FEED_ROWS feed rows are allowed"
        }
        val seen = HashSet<String>()
        report.feeds.forEachIndexed { i, row ->
            val name = row.name.trim()
            if (name.isEmpty()) {
                errors += "feeds[$i].name: is required"
            } else {
                if (name.length > MAX_FEED_NAME_LEN) {
                    errors += "feeds[$i].name: must be $MAX_FEED_NAME_LEN characters or fewer"
                }
                if (!seen.add(name.lowercase(Locale.ROOT))) {
                    errors += "feeds[$i].name: duplicate feed \"$name\" (names must be unique, ignoring case)"
                }
            }
            if (!Numbers.isValidQty(row.balance)) {
                errors += "feeds[$i].balance: must be a number between 0 and $MAX_FEED_TEXT with at most 2 decimal places"
            }
            if (!Numbers.isValidQty(row.usedToday)) {
                errors += "feeds[$i].used_today: must be a number between 0 and $MAX_FEED_TEXT with at most 2 decimal places"
            }
        }
    }
}
