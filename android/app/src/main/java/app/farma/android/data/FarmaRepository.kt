package app.farma.android.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.farma.android.domain.PullDecision
import app.farma.android.domain.PushApply
import app.farma.android.domain.PushDecision
import app.farma.android.domain.ReportCodec
import app.farma.android.domain.ReportFormatException
import app.farma.android.domain.ReportMerge
import app.farma.android.domain.SaveOutcome
import app.farma.android.sync.SyncKind
import org.json.JSONArray

/**
 * SQLite persistence for the profile and date-keyed reports.
 *
 * All access goes through one process-wide lock so the foreground store and the WorkManager
 * retry worker never interleave a read-modify-write (e.g. a pull merging while the user
 * edits). Network calls never happen while holding the lock.
 */
class FarmaRepository(context: Context) {
    private val helper = FarmaDb(context.applicationContext)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---- profile ----------------------------------------------------------------------

    fun getProfile(): Profile? = synchronized(LOCK) {
        db.query("profile", null, "id=1", null, null, null, null).use { c ->
            if (!c.moveToFirst()) return@synchronized null
            Profile(
                farmKey = c.getString(c.getColumnIndexOrThrow("farm_key")),
                farmName = c.getString(c.getColumnIndexOrThrow("farm_name")),
                reporterName = c.getString(c.getColumnIndexOrThrow("reporter_name")),
                serverUrl = c.getString(c.getColumnIndexOrThrow("server_url")),
                joinedAt = c.getLong(c.getColumnIndexOrThrow("joined_at")),
                lastSyncMs = c.longOrNull("last_sync_ms"),
                lastAttemptKind = c.getString(c.getColumnIndexOrThrow("last_attempt_kind")),
                lastAttemptMessage = c.getString(c.getColumnIndexOrThrow("last_attempt_message")),
            )
        }
    }

    fun saveProfile(profile: Profile) = synchronized(LOCK) { writeProfile(profile) }

    /** Updates identity fields only; sync metadata columns are left untouched. */
    fun saveProfileIdentity(farmName: String, reporterName: String) = synchronized(LOCK) {
        val cv = ContentValues().apply {
            put("farm_name", farmName)
            put("reporter_name", reporterName)
        }
        db.update("profile", cv, "id=1", null)
    }

    /** Start over: clears this device's profile and every local report. */
    fun clearAll() = synchronized(LOCK) {
        db.beginTransaction()
        try {
            db.delete("reports", null, null)
            db.delete("profile", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** A new farm replaces any leftover local data with the profile + its seeded first report. */
    fun createFarm(profile: Profile, seededReport: Report) = synchronized(LOCK) {
        db.beginTransaction()
        try {
            db.delete("reports", null, null)
            db.delete("profile", null, null)
            writeProfile(profile)
            writeDirty(seededReport, existing = null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Joining saves the profile and the pulled reports (exact server set) in one transaction. */
    fun saveJoin(profile: Profile, reports: List<Report>) = synchronized(LOCK) {
        db.beginTransaction()
        try {
            db.delete("reports", null, null)
            db.delete("profile", null, null)
            writeProfile(profile)
            reports.forEach { writeClean(it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Switching to another server: keep every local report but mark them all dirty so the
     * first save provisions the farm on the new server and the pull merges whatever is
     * already there (the server's stale/newer canonical version still wins per report).
     */
    fun changeServer(profile: Profile) = synchronized(LOCK) {
        db.beginTransaction()
        try {
            writeProfile(profile.copy(lastSyncMs = null, lastAttemptKind = "", lastAttemptMessage = ""))
            db.update(
                "reports",
                ContentValues().apply {
                    put("dirty", 1)
                    put("error", "[]")
                },
                null,
                null,
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Records the outcome of a sync attempt on the profile ("ok", "offline" or "error"). */
    fun recordAttempt(kind: SyncKind, message: String) = synchronized(LOCK) {
        val cv = ContentValues()
        when (kind) {
            SyncKind.OK -> {
                cv.put("last_sync_ms", System.currentTimeMillis())
                cv.put("last_attempt_kind", "ok")
                cv.put("last_attempt_message", "")
            }
            SyncKind.OFFLINE -> {
                cv.put("last_attempt_kind", "offline")
                cv.put("last_attempt_message", message.take(500))
            }
            SyncKind.ERROR -> {
                cv.put("last_attempt_kind", "error")
                cv.put("last_attempt_message", message.take(500))
            }
        }
        db.update("profile", cv, "id=1", null)
    }

    // ---- reports ----------------------------------------------------------------------

    fun getReport(date: String): StoredReport? = synchronized(LOCK) { readRow(date) }

    fun listReports(): List<StoredReport> = synchronized(LOCK) {
        db.query("reports", null, null, null, null, null, "report_date ASC").use { c ->
            val out = ArrayList<StoredReport>()
            while (c.moveToNext()) readRow(c)?.let { out += it }
            out
        }
    }

    fun dirtyReports(): List<StoredReport> = synchronized(LOCK) {
        db.query("reports", null, "dirty=1", null, null, null, "report_date ASC").use { c ->
            val out = ArrayList<StoredReport>()
            while (c.moveToNext()) readRow(c)?.let { out += it }
            out
        }
    }

    fun dirtyCount(): Int = synchronized(LOCK) {
        db.rawQuery("SELECT COUNT(*) FROM reports WHERE dirty=1", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** Latest persisted report strictly before [date] (used to seed a new day's draft). */
    fun latestBefore(date: String): StoredReport? = synchronized(LOCK) {
        db.query("reports", null, "report_date < ?", arrayOf(date), null, null, "report_date DESC", "1").use { c ->
            if (c.moveToFirst()) readRow(c) else null
        }
    }

    /**
     * Saves a local edit (or a shared draft) as dirty. Editing clears any previous server
     * validation error for the row; the last known server marker is kept so LWW still works
     * once the row becomes clean again.
     */
    fun upsertLocalDirty(report: Report) = synchronized(LOCK) {
        writeDirty(report, existing = readRow(report.reportDate))
    }

    /**
     * Applies a save response to the local row. The decision is made against the *current*
     * row under the lock, so if the user edited while the request was in flight the newer
     * local edit is kept dirty instead of being overwritten by the response.
     */
    fun applyPushOutcome(date: String, snapshotUpdatedAt: Long, outcome: SaveOutcome): PushApply = synchronized(LOCK) {
        // A sync that was in flight when the user started over must not write into the cleared DB.
        if (getProfile() == null) return@synchronized PushApply.SKIPPED
        val row = readRow(date) ?: return@synchronized PushApply.SKIPPED
        when (val decision = ReportMerge.pushDecision(row, snapshotUpdatedAt, outcome)) {
            is PushDecision.MarkClean -> {
                val canonical = decision.report
                val cv = ContentValues().apply {
                    put("payload", ReportCodec.toStorageJson(canonical))
                    put("updated_at", canonical.updatedAt)
                    putServerUpdatedAt(this, canonical.serverUpdatedAt)
                    put("dirty", 0)
                    put("error", "[]")
                    put("synced_at", System.currentTimeMillis())
                }
                db.update("reports", cv, "report_date=?", arrayOf(date))
                PushApply.CLEANED
            }
            is PushDecision.RecordErrors -> {
                val cv = ContentValues().apply { put("error", encodeErrors(decision.errors)) }
                db.update(
                    "reports",
                    cv,
                    "report_date=? AND updated_at=$snapshotUpdatedAt AND dirty=1",
                    arrayOf(date),
                )
                PushApply.ERRORS_RECORDED
            }
            PushDecision.KeepDirty -> PushApply.SKIPPED
        }
    }

    /**
     * Merges one canonical report from `daily_report_pull` (LWW; a dirty local row wins).
     * The choose-and-write step is atomic under the lock.
     */
    fun applyPull(server: Report): PullDecision = synchronized(LOCK) {
        // Never insert reports into a cleared DB (e.g. an in-flight sync racing "Start over").
        if (getProfile() == null) return@synchronized PullDecision.Keep
        val local = readRow(server.reportDate)
        val decision = ReportMerge.pullDecision(local, server)
        when (decision) {
            is PullDecision.Insert, is PullDecision.Replace -> writeClean(server)
            PullDecision.Keep -> Unit
        }
        decision
    }

    fun close() {
        helper.close()
    }

    // ---- internals --------------------------------------------------------------------

    private fun readRow(date: String): StoredReport? =
        db.query("reports", null, "report_date=?", arrayOf(date), null, null, null).use { c ->
            if (c.moveToFirst()) readRow(c) else null
        }

    private fun readRow(c: Cursor): StoredReport? {
        val payload = c.getString(c.getColumnIndexOrThrow("payload"))
        val report = try {
            // validateDomain=false: a locally saved row that needs fixing must stay loadable
            // so it can be edited and surfaced, never silently dropped.
            ReportCodec.fromJson(payload, validateDomain = false)
        } catch (_: ReportFormatException) {
            return null
        }
        return StoredReport(
            report = report,
            dirty = c.getInt(c.getColumnIndexOrThrow("dirty")) != 0,
            error = decodeErrors(c.getString(c.getColumnIndexOrThrow("error"))),
            syncedAt = c.longOrNull("synced_at"),
        )
    }

    private fun writeProfile(profile: Profile) {
        val cv = ContentValues().apply {
            put("id", 1)
            put("farm_key", profile.farmKey)
            put("farm_name", profile.farmName)
            put("reporter_name", profile.reporterName)
            put("server_url", profile.serverUrl)
            put("joined_at", profile.joinedAt)
            if (profile.lastSyncMs == null) putNull("last_sync_ms") else put("last_sync_ms", profile.lastSyncMs)
            put("last_attempt_kind", profile.lastAttemptKind)
            put("last_attempt_message", profile.lastAttemptMessage)
        }
        db.insertWithOnConflict("profile", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun writeDirty(report: Report, existing: StoredReport?) {
        val serverMark = report.serverUpdatedAt ?: existing?.report?.serverUpdatedAt
        val cv = ContentValues().apply {
            put("report_date", report.reportDate)
            put("payload", ReportCodec.toStorageJson(report))
            put("updated_at", report.updatedAt)
            putServerUpdatedAt(this, serverMark)
            put("dirty", 1)
            put("error", "[]")
            if (existing?.syncedAt == null) putNull("synced_at") else put("synced_at", existing.syncedAt)
        }
        db.insertWithOnConflict("reports", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun writeClean(report: Report) {
        val cv = ContentValues().apply {
            put("report_date", report.reportDate)
            put("payload", ReportCodec.toStorageJson(report))
            put("updated_at", report.updatedAt)
            putServerUpdatedAt(this, report.serverUpdatedAt)
            put("dirty", 0)
            put("error", "[]")
            put("synced_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict("reports", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun putServerUpdatedAt(cv: ContentValues, value: Long?) {
        if (value == null) cv.putNull("server_updated_at") else cv.put("server_updated_at", value)
    }

    private fun Cursor.longOrNull(column: String): Long? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getLong(index)
    }

    private fun encodeErrors(errors: List<String>): String = JSONArray().apply { errors.forEach { put(it) } }.toString()

    private fun decodeErrors(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val value = arr.opt(i)
                if (value is String && value.isNotBlank()) out += value
            }
            out
        } catch (_: Exception) {
            raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    companion object {
        private val LOCK = Any()
    }
}
