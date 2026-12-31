package app.farma.android

import app.farma.android.domain.SyncPillKind
import app.farma.android.domain.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncStatusTest {

    private fun kind(
        syncing: Boolean = false,
        pending: Int = 0,
        last: String = "ok",
        invalidDirty: Int = 0,
        localErrors: Int = 0,
        serverErrors: Int = 0,
    ): SyncPillKind = SyncStatus.kind(syncing, pending, last, invalidDirty, localErrors, serverErrors)

    @Test
    fun `syncing has the highest priority`() {
        assertEquals(SyncPillKind.SYNCING, kind(syncing = true))
        assertEquals(SyncPillKind.SYNCING, kind(syncing = true, pending = 3, last = "error", invalidDirty = 2, localErrors = 1, serverErrors = 1))
    }

    @Test
    fun `local validation problems show before sync errors and offline`() {
        assertEquals(SyncPillKind.INVALID, kind(pending = 1, last = "offline", invalidDirty = 1))
        assertEquals(SyncPillKind.INVALID, kind(pending = 0, last = "ok", localErrors = 1))
        assertEquals(SyncPillKind.INVALID, kind(pending = 0, last = "error", serverErrors = 1, localErrors = 1))
    }

    @Test
    fun `server rejection or a failed attempt shows the sync error pill`() {
        assertEquals(SyncPillKind.ERROR, kind(pending = 1, last = "ok", serverErrors = 1))
        assertEquals(SyncPillKind.ERROR, kind(pending = 1, last = "error"))
        // An error is more important than an older offline marker.
        assertEquals(SyncPillKind.ERROR, kind(pending = 0, last = "error"))
        assertEquals(SyncPillKind.ERROR, kind(pending = 0, last = "offline", serverErrors = 1))
    }

    @Test
    fun `offline shows waiting count until something newer happens`() {
        assertEquals(SyncPillKind.OFFLINE, kind(pending = 1, last = "offline"))
        assertEquals(SyncPillKind.OFFLINE, kind(pending = 0, last = "offline"))
        assertEquals(SyncPillKind.PENDING, kind(pending = 2, last = "ok"))
        // Online with a pending report but no failure yet: pending, not offline.
        assertEquals(SyncPillKind.PENDING, kind(pending = 1, last = ""))
    }

    @Test
    fun `clean and validated shows synced`() {
        assertEquals(SyncPillKind.SYNCED, kind())
        assertEquals(SyncPillKind.SYNCED, kind(pending = 0, last = "ok"))
        assertEquals(SyncPillKind.SYNCED, kind(pending = 0, last = ""))
    }

    @Test
    fun `labels match the product wording`() {
        assertEquals("Synced · validated", SyncStatus.label(SyncPillKind.SYNCED, 0))
        assertEquals("Syncing…", SyncStatus.label(SyncPillKind.SYNCING, 2))
        assertEquals("Offline · 1 waiting", SyncStatus.label(SyncPillKind.OFFLINE, 1))
        assertEquals("Offline · 3 waiting", SyncStatus.label(SyncPillKind.OFFLINE, 3))
        assertEquals("Offline", SyncStatus.label(SyncPillKind.OFFLINE, 0))
        assertEquals("Sync error — tap to retry", SyncStatus.label(SyncPillKind.ERROR, 1))
        assertEquals("1 waiting to sync", SyncStatus.label(SyncPillKind.PENDING, 1))
        assertEquals("Fix errors to sync", SyncStatus.label(SyncPillKind.INVALID, 1))
        assertEquals("Fix errors to share", SyncStatus.label(SyncPillKind.INVALID, 0))
    }

    @Test
    fun `report count wording is singular for one`() {
        assertEquals("0 reports", SyncStatus.reports(0))
        assertEquals("1 report", SyncStatus.reports(1))
        assertEquals("2 reports", SyncStatus.reports(2))
    }
}
