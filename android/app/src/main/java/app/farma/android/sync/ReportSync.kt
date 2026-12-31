package app.farma.android.sync

import app.farma.android.data.FarmaRepository
import app.farma.android.data.Profile
import app.farma.android.domain.Dates
import app.farma.android.domain.PushApply
import app.farma.android.domain.ReportCodec
import app.farma.android.domain.ReportFormatException
import app.farma.android.domain.ReportValidator
import app.farma.android.domain.SaveOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class SyncKind { OK, OFFLINE, ERROR }

data class SyncOutcome(
    val kind: SyncKind,
    val message: String = "",
    val pending: Int = 0,
    /** Dirty reports that fail local validation (kept dirty; retrying will not help). */
    val localInvalid: Int = 0,
    /** Reports the server rejected as invalid (kept dirty with their server errors). */
    val serverRejected: Int = 0,
    /** Reports still dirty because of a transient/network failure (retry can help). */
    val transientFailures: Int = 0,
)

/** Process-wide lock so foreground syncs and the WorkManager retry never overlap. */
object SyncLock {
    val mutex = Mutex()
}

/**
 * Hosted-first report sync, exactly in the contract's order:
 *
 *  1. Push every dirty report (oldest date first) via `daily_report_save`.
 *     accepted -> canonical clean; stale -> returned canonical clean; invalid -> keep dirty
 *     and store the server errors; network failure -> stop and stay dirty/offline.
 *  2. Pull all reports via `daily_report_pull` and merge LWW (dirty local wins; clean local
 *     takes a newer server version). A pull "not found" for an existing farm is an error.
 *  3. Record the attempt on the profile (last sync / offline / error) and report the outcome.
 *
 * The farm is auto-provisioned by the first accepted save of the seeded report, so starting
 * a new farm makes its key joinable as soon as that save succeeds.
 */
class ReportSync(
    private val repo: FarmaRepository,
    private val apiFactory: (String) -> FarmaApi = { FarmaApi(it) },
    private val today: () -> LocalDate = { Dates.today() },
) {
    suspend fun sync(): SyncOutcome = withContext(Dispatchers.IO) {
        SyncLock.mutex.withLock { runSync() }
    }

    private fun sameSession(profile: Profile): Boolean {
        val current = repo.getProfile() ?: return false
        return current.farmKey == profile.farmKey && current.serverUrl == profile.serverUrl
    }

    private suspend fun runSync(): SyncOutcome {
        val profile = repo.getProfile() ?: return SyncOutcome(SyncKind.OK)
        val api = apiFactory(profile.serverUrl)
        val errors = ArrayList<String>()
        var offline = false
        var offlineMessage = ""
        var localInvalid = 0
        var serverRejected = 0
        var transientFailures = 0

        // 1. Push dirty reports first.
        for (row in repo.dirtyReports()) {
            if (!sameSession(profile)) return SyncOutcome(SyncKind.OK, pending = repo.dirtyCount())
            val report = row.report

            val localErrors = ReportValidator.validate(report, today())
            if (localErrors.isNotEmpty()) {
                localInvalid++
                continue
            }

            val payload = try {
                ReportCodec.encodePayload(report)
            } catch (e: ReportFormatException) {
                localInvalid++
                // Keeps the row dirty and stores the reason on it; nothing is discarded.
                val applied = repo.applyPushOutcome(
                    report.reportDate,
                    report.updatedAt,
                    SaveOutcome.Invalid(listOf(e.message ?: "This report could not be prepared for sync.")),
                )
                if (applied == PushApply.ERRORS_RECORDED) serverRejected++
                continue
            }

            val outcome = try {
                api.save(profile.farmKey, payload)
            } catch (e: NetworkException) {
                offline = true
                offlineMessage = e.message ?: "Could not reach the server."
                break
            } catch (e: ApiException) {
                transientFailures++
                errors += e.message ?: "The server could not save the report."
                continue
            }

            if (!sameSession(profile)) return SyncOutcome(SyncKind.OK, pending = repo.dirtyCount())

            val applied = repo.applyPushOutcome(report.reportDate, report.updatedAt, outcome)
            when (outcome) {
                is SaveOutcome.Accepted, is SaveOutcome.Stale -> Unit
                is SaveOutcome.Invalid -> if (applied == PushApply.ERRORS_RECORDED) {
                    serverRejected++
                    errors += outcome.errors
                }
            }
        }

        // 2. Pull everything and merge, unless the network already failed.
        if (!offline && sameSession(profile)) {
            val pullResult = try {
                api.pull(profile.farmKey)
            } catch (e: NetworkException) {
                offline = true
                offlineMessage = e.message ?: "Could not reach the server."
                null
            } catch (e: ApiException) {
                transientFailures++
                errors += e.message ?: "The server could not send the farm's reports."
                null
            }
            if (pullResult is PullResult.Found) {
                for (serverReport in pullResult.reports) {
                    if (!sameSession(profile)) return SyncOutcome(SyncKind.OK, pending = repo.dirtyCount())
                    repo.applyPull(serverReport)
                }
            } else if (pullResult is PullResult.NotFound) {
                errors += "This farm key was not found on the server. Your reports are still saved on this phone."
            }
        }

        // 3. Record the attempt and report the outcome.
        val pending = repo.dirtyCount()
        val kind = when {
            offline -> SyncKind.OFFLINE
            errors.isNotEmpty() || localInvalid > 0 || serverRejected > 0 || transientFailures > 0 -> SyncKind.ERROR
            else -> SyncKind.OK
        }
        val message = when {
            offline -> offlineMessage
            errors.isNotEmpty() -> errors.first()
            localInvalid > 0 -> "Fix the highlighted report errors to sync."
            serverRejected > 0 -> "The server rejected a report. It is still saved on this phone."
            else -> ""
        }
        if (sameSession(profile)) repo.recordAttempt(kind, message)

        return SyncOutcome(
            kind = kind,
            message = message,
            pending = pending,
            localInvalid = localInvalid,
            serverRejected = serverRejected,
            transientFailures = transientFailures,
        )
    }
}
