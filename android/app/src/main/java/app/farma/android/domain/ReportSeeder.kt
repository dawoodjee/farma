package app.farma.android.domain

import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.data.Report

/**
 * Creates a new day's draft. A brand-new farm starts from the familiar default rows; an
 * existing farm carries the latest earlier report's species counts and feed balances
 * forward, resetting "Used today" and the four change counters to zero.
 */
object ReportSeeder {
    val DEFAULT_SPECIES: List<String> = listOf(
        "Pig", "Goat", "Sheep", "V.chicken", "Ducks", "Geese", "Guineafowl"
    )
    val DEFAULT_FEEDS: List<String> = listOf(
        "Maize", "No. 3", "Weaner", "Grower", "W. Pellet"
    )

    /** Defaults for a new farm (or a farm with no earlier report): every number is zero. */
    fun blank(date: String, farmName: String, reporterName: String, nowMs: Long): Report = Report(
        reportDate = date,
        farmName = farmName,
        reporterName = reporterName,
        livestock = DEFAULT_SPECIES.map { LivestockRow(it, 0) },
        events = Events(),
        feeds = DEFAULT_FEEDS.map { FeedRow(it, 0.0, 0.0) },
        updatedAt = nowMs,
    )

    /** Seeds [date] from [previous] (the latest report before that date), or defaults if none. */
    fun seed(date: String, previous: Report?, farmName: String, reporterName: String, nowMs: Long): Report {
        if (previous == null) return blank(date, farmName, reporterName, nowMs)
        return Report(
            reportDate = date,
            farmName = farmName,
            reporterName = reporterName,
            livestock = previous.livestock.map { LivestockRow(it.species, it.count) },
            events = Events(),
            feeds = previous.feeds.map { FeedRow(it.name, Numbers.round2(it.balance), 0.0) },
            updatedAt = nowMs,
        )
    }
}
