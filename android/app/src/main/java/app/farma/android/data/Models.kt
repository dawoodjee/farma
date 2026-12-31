package app.farma.android.data

/** Limits mirrored from docs/REPORT_SYNC_CONTRACT.md. */
const val MAX_FARM_NAME_LEN = 80
const val MAX_REPORTER_NAME_LEN = 80
const val MAX_SPECIES_LEN = 40
const val MAX_FEED_NAME_LEN = 50
const val MAX_LIVESTOCK_ROWS = 50
const val MAX_FEED_ROWS = 50
const val MAX_COUNT = 1_000_000
const val MAX_FEED_QTY = 10_000_000.0

/** The four "Today's changes" counters, in report order. */
enum class EventKind(val label: String, val payloadKey: String) {
    BIRTHS("Births", "births"),
    MORTALITY("Mortality", "mortality"),
    SOLD("Sold", "sold"),
    CULLED("Culled", "culled"),
}

data class Events(
    val births: Int = 0,
    val mortality: Int = 0,
    val sold: Int = 0,
    val culled: Int = 0,
) {
    fun get(kind: EventKind): Int = when (kind) {
        EventKind.BIRTHS -> births
        EventKind.MORTALITY -> mortality
        EventKind.SOLD -> sold
        EventKind.CULLED -> culled
    }

    fun with(kind: EventKind, value: Int): Events = when (kind) {
        EventKind.BIRTHS -> copy(births = value)
        EventKind.MORTALITY -> copy(mortality = value)
        EventKind.SOLD -> copy(sold = value)
        EventKind.CULLED -> copy(culled = value)
    }
}

data class LivestockRow(val species: String, val count: Int)

data class FeedRow(val name: String, val balance: Double, val usedToday: Double)

/**
 * One day's report. [serverId] and [serverUpdatedAt] are local mirrors of the canonical
 * report metadata and are never sent in the save payload.
 */
data class Report(
    val reportDate: String,
    val farmName: String,
    val reporterName: String,
    val livestock: List<LivestockRow>,
    val events: Events,
    val feeds: List<FeedRow>,
    val updatedAt: Long,
    val serverId: String? = null,
    val serverUpdatedAt: Long? = null,
)

/** Local identity for this device's farm. [serverUrl] is always the effective base URL. */
data class Profile(
    val farmKey: String,
    val farmName: String,
    val reporterName: String,
    val serverUrl: String,
    val joinedAt: Long,
    val lastSyncMs: Long? = null,
    val lastAttemptKind: String = "",
    val lastAttemptMessage: String = "",
)

/** A report as persisted locally, with its sync bookkeeping. */
data class StoredReport(
    val report: Report,
    val dirty: Boolean,
    val error: List<String> = emptyList(),
    val syncedAt: Long? = null,
)
