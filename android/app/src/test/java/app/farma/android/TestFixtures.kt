package app.farma.android

import app.farma.android.data.Events
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.data.Report
import java.time.LocalDate

/** Shared, deterministic report examples for the JVM tests. */
object Fixtures {
    const val DATE = "2026-12-30"
    val TODAY: LocalDate = LocalDate.of(2026, 12, 30)
    const val UPDATED_AT = 1_798_640_000_000L
    const val SERVER_TIME = 1_798_640_001_234L

    val EXAMPLE_SPECIES = listOf("Pig", "Goat", "Sheep", "V.chicken", "Ducks", "Geese", "Guineafowl")
    val EXAMPLE_FEEDS = listOf("Maize", "No. 3", "Weaner", "Grower", "W. Pellet")

    /** The familiar example day from the README: 30/12/2026, Sample Farm. */
    fun exampleReport(date: String = DATE, updatedAt: Long = UPDATED_AT): Report = Report(
        reportDate = date,
        farmName = "Sample Farm",
        reporterName = "Chanda",
        livestock = listOf(
            LivestockRow("Pig", 649),
            LivestockRow("Goat", 9),
            LivestockRow("Sheep", 35),
            LivestockRow("V.chicken", 4),
            LivestockRow("Ducks", 36),
            LivestockRow("Geese", 9),
            LivestockRow("Guineafowl", 4),
        ),
        events = Events(births = 0, mortality = 0, sold = 0, culled = 2),
        feeds = listOf(
            FeedRow("Maize", 0.0, 4.0),
            FeedRow("No. 3", 0.0, 30.0),
            FeedRow("Weaner", 0.0, 1.0),
            FeedRow("Grower", 0.0, 1.0),
            FeedRow("W. Pellet", 0.0, 0.5),
        ),
        updatedAt = updatedAt,
    )

    /** The contract document's payload example (Mwamba Piggery, Chanda). */
    fun contractReport(date: String = DATE, updatedAt: Long = UPDATED_AT): Report = Report(
        reportDate = date,
        farmName = "Mwamba Piggery",
        reporterName = "Chanda",
        livestock = listOf(LivestockRow("Pig", 649), LivestockRow("Goat", 9)),
        events = Events(culled = 2),
        feeds = listOf(FeedRow("Maize", 0.0, 4.0), FeedRow("No. 3", 0.0, 30.0)),
        updatedAt = updatedAt,
    )

    /** Small valid report: one species, one feed, blank reporter, zero timestamp/values. */
    fun minimal(date: String = DATE, updatedAt: Long = 0L): Report = Report(
        reportDate = date,
        farmName = "Farm",
        reporterName = "",
        livestock = listOf(LivestockRow("Pig", 0)),
        events = Events(),
        feeds = listOf(FeedRow("Maize", 0.0, 0.0)),
        updatedAt = updatedAt,
    )

    fun name(n: Int, length: Int, prefix: String): String =
        (prefix + n.toString().padStart(3, '0')).padEnd(length, 'x').take(length)
}
