package app.farma.android.domain

import app.farma.android.data.Report
import app.farma.android.data.StoredReport

/** Result of a single `daily_report_save` call, from the client's point of view. */
sealed interface SaveOutcome {
    /** Server stored (or idempotently re-accepted) the report; [report] is canonical. */
    data class Accepted(val report: Report) : SaveOutcome

    /** Server already had a newer client timestamp; [report] is the current canonical report. */
    data class Stale(val report: Report) : SaveOutcome

    /** Domain validation failed; nothing was stored and the farm was not created. */
    data class Invalid(val errors: List<String>) : SaveOutcome
}

/** What to do with the local row after a save response is compared with the current row. */
sealed interface PushDecision {
    /** Replace local content with the server's canonical report and mark it clean. */
    data class MarkClean(val report: Report) : PushDecision

    /** Keep the local row dirty and surface the server's validation errors. */
    data class RecordErrors(val errors: List<String>) : PushDecision

    /** The local row changed since it was sent (or is already clean); do not touch it. */
    data object KeepDirty : PushDecision
}

/** What to do with the local row after a report arrives from `daily_report_pull`. */
sealed interface PullDecision {
    /** No local row for this date: store the server report as clean. */
    data class Insert(val report: Report) : PullDecision

    /** Local row is clean and the server has a newer version: take the server report. */
    data class Replace(val report: Report) : PullDecision

    /** Keep the local row (dirty local wins; clean local is same or newer than server). */
    data object Keep : PullDecision
}

/** Outcome of applying a save response to the local store. */
enum class PushApply { CLEANED, ERRORS_RECORDED, SKIPPED }

/**
 * Pure merge / LWW rules from docs/REPORT_SYNC_CONTRACT.md:
 *
 *  - Push: accepted -> canonical clean; stale -> server canonical clean; invalid -> keep
 *    local dirty with the server errors; never silently discard.
 *  - Pull: a dirty local report wins until it has been pushed; clean local reports take
 *    the server version when its `server_updated_at` is newer.
 *  - A response is only applied if the local row is still the version that was sent, so an
 *    edit made while the request was in flight is never overwritten.
 */
object ReportMerge {
    /** Client timestamps must strictly increase for local edits so a save is never stale. */
    fun nextUpdatedAt(previous: Long, nowMs: Long): Long = if (nowMs > previous) nowMs else previous + 1

    fun pushDecision(local: StoredReport, snapshotUpdatedAt: Long, outcome: SaveOutcome): PushDecision {
        if (!local.dirty || local.report.updatedAt != snapshotUpdatedAt) return PushDecision.KeepDirty
        return when (outcome) {
            is SaveOutcome.Accepted -> PushDecision.MarkClean(outcome.report)
            is SaveOutcome.Stale -> PushDecision.MarkClean(outcome.report)
            is SaveOutcome.Invalid -> PushDecision.RecordErrors(
                outcome.errors.ifEmpty { listOf("The server rejected this report.") }
            )
        }
    }

    fun pullDecision(local: StoredReport?, server: Report): PullDecision {
        if (local == null) return PullDecision.Insert(server)
        if (local.dirty) return PullDecision.Keep
        val localMark = local.report.serverUpdatedAt
        val serverMark = server.serverUpdatedAt ?: 0L
        return if (localMark == null || serverMark > localMark) PullDecision.Replace(server) else PullDecision.Keep
    }
}
