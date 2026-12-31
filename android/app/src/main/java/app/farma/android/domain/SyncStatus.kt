package app.farma.android.domain

enum class SyncPillKind { SYNCING, INVALID, ERROR, OFFLINE, PENDING, SYNCED }

/**
 * The header sync pill. Pure so the priority order is unit-tested:
 * syncing > local validation problems > server/sync errors > offline > pending > synced.
 */
object SyncStatus {
    fun kind(
        syncing: Boolean,
        pending: Int,
        lastAttemptKind: String,
        invalidDirty: Int,
        currentLocalErrors: Int,
        currentServerErrors: Int,
    ): SyncPillKind = when {
        syncing -> SyncPillKind.SYNCING
        invalidDirty > 0 || currentLocalErrors > 0 -> SyncPillKind.INVALID
        currentServerErrors > 0 || lastAttemptKind == "error" -> SyncPillKind.ERROR
        lastAttemptKind == "offline" -> SyncPillKind.OFFLINE
        pending > 0 -> SyncPillKind.PENDING
        else -> SyncPillKind.SYNCED
    }

    fun label(kind: SyncPillKind, pending: Int): String = when (kind) {
        SyncPillKind.SYNCING -> "Syncing…"
        SyncPillKind.INVALID -> if (pending > 0) "Fix errors to sync" else "Fix errors to share"
        SyncPillKind.ERROR -> "Sync error — tap to retry"
        SyncPillKind.OFFLINE -> if (pending > 0) "Offline · $pending waiting" else "Offline"
        SyncPillKind.PENDING -> "$pending waiting to sync"
        SyncPillKind.SYNCED -> "Synced · validated"
    }

    fun reports(n: Int): String = if (n == 1) "1 report" else "$n reports"
}
