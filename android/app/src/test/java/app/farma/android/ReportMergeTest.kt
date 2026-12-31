package app.farma.android

import app.farma.android.data.Report
import app.farma.android.data.StoredReport
import app.farma.android.domain.PullDecision
import app.farma.android.domain.PushDecision
import app.farma.android.domain.ReportMerge
import app.farma.android.domain.SaveOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportMergeTest {

    private fun canonical(updatedAt: Long, serverUpdatedAt: Long?, id: String? = "FR-1"): Report =
        Fixtures.contractReport(updatedAt = updatedAt).copy(serverId = id, serverUpdatedAt = serverUpdatedAt)

    private fun local(report: Report, dirty: Boolean): StoredReport = StoredReport(report = report, dirty = dirty)

    // ---- client timestamp bumps -------------------------------------------------------

    @Test
    fun `edit timestamps increase strictly even if the clock does not`() {
        assertEquals(200L, ReportMerge.nextUpdatedAt(previous = 100L, nowMs = 200L))
        assertEquals(101L, ReportMerge.nextUpdatedAt(previous = 100L, nowMs = 100L))
        assertEquals(101L, ReportMerge.nextUpdatedAt(previous = 100L, nowMs = 50L))
        assertEquals(1L, ReportMerge.nextUpdatedAt(previous = 0L, nowMs = 0L))
        assertEquals(1_798_640_000_001L, ReportMerge.nextUpdatedAt(previous = 1_798_640_000_000L, nowMs = 1_798_640_000_000L))
    }

    // ---- push decisions ---------------------------------------------------------------

    @Test
    fun `accepted replaces the local row with the canonical report and marks it clean`() {
        val localRow = local(canonical(updatedAt = 500L, serverUpdatedAt = null), dirty = true)
        val serverCanonical = canonical(updatedAt = 500L, serverUpdatedAt = 2_000L, id = "FR-ACCEPTED")
        val decision = ReportMerge.pushDecision(localRow, snapshotUpdatedAt = 500L, outcome = SaveOutcome.Accepted(serverCanonical))
        assertTrue(decision is PushDecision.MarkClean)
        val clean = (decision as PushDecision.MarkClean).report
        assertSame(serverCanonical, clean)
        assertEquals("FR-ACCEPTED", clean.serverId)
        assertEquals(2_000L, clean.serverUpdatedAt)
    }

    @Test
    fun `stale uses the returned server canonical and marks it clean`() {
        val localRow = local(canonical(updatedAt = 500L, serverUpdatedAt = 100L), dirty = true)
        val serverCanonical = canonical(updatedAt = 900L, serverUpdatedAt = 2_000L, id = "FR-NEWER")
        val decision = ReportMerge.pushDecision(localRow, snapshotUpdatedAt = 500L, outcome = SaveOutcome.Stale(serverCanonical))
        assertTrue(decision is PushDecision.MarkClean)
        val clean = (decision as PushDecision.MarkClean).report
        assertSame(serverCanonical, clean)
        assertEquals(900L, clean.updatedAt)
        assertEquals(2_000L, clean.serverUpdatedAt)
    }

    @Test
    fun `invalid keeps the local report dirty and records the server errors`() {
        val localRow = local(canonical(updatedAt = 500L, serverUpdatedAt = null), dirty = true)
        val errors = listOf("feeds[1].used_today: must be a number between 0 and 10000000 with at most 2 decimal places")
        val decision = ReportMerge.pushDecision(localRow, snapshotUpdatedAt = 500L, outcome = SaveOutcome.Invalid(errors))
        assertTrue(decision is PushDecision.RecordErrors)
        assertEquals(errors, (decision as PushDecision.RecordErrors).errors)
        // An empty error list still surfaces a human message.
        val generic = ReportMerge.pushDecision(localRow, snapshotUpdatedAt = 500L, outcome = SaveOutcome.Invalid(emptyList()))
        assertTrue((generic as PushDecision.RecordErrors).errors.isNotEmpty())
    }

    @Test
    fun `a response never overwrites an edit made while the request was in flight`() {
        // Sent T5; the user tapped + while the network call was running, so the current row is T6.
        val newerLocal = local(canonical(updatedAt = 600L, serverUpdatedAt = null), dirty = true)
        val acceptedT5 = SaveOutcome.Accepted(canonical(updatedAt = 500L, serverUpdatedAt = 2_000L))
        val staleT5 = SaveOutcome.Stale(canonical(updatedAt = 900L, serverUpdatedAt = 2_000L))
        val invalidT5 = SaveOutcome.Invalid(listOf("farm_name: is required"))

        assertEquals(PushDecision.KeepDirty, ReportMerge.pushDecision(newerLocal, snapshotUpdatedAt = 500L, outcome = acceptedT5))
        assertEquals(PushDecision.KeepDirty, ReportMerge.pushDecision(newerLocal, snapshotUpdatedAt = 500L, outcome = staleT5))
        assertEquals(PushDecision.KeepDirty, ReportMerge.pushDecision(newerLocal, snapshotUpdatedAt = 500L, outcome = invalidT5))
    }

    @Test
    fun `clean or missing local rows are never changed by a late push response`() {
        val cleanRow = local(canonical(updatedAt = 500L, serverUpdatedAt = 2_000L), dirty = false)
        val accepted = SaveOutcome.Accepted(canonical(updatedAt = 500L, serverUpdatedAt = 3_000L))
        assertEquals(PushDecision.KeepDirty, ReportMerge.pushDecision(cleanRow, snapshotUpdatedAt = 500L, outcome = accepted))
    }

    // ---- pull decisions ---------------------------------------------------------------

    @Test
    fun `pull inserts a report that is not on the phone yet`() {
        val server = canonical(updatedAt = 500L, serverUpdatedAt = 2_000L)
        val decision = ReportMerge.pullDecision(null, server)
        assertTrue(decision is PullDecision.Insert)
        assertSame(server, (decision as PullDecision.Insert).report)
    }

    @Test
    fun `dirty local wins over any server version until it is pushed`() {
        val dirtyLocal = local(canonical(updatedAt = 500L, serverUpdatedAt = 100L), dirty = true)
        val newerServer = canonical(updatedAt = 900L, serverUpdatedAt = 9_999L)
        assertSame(PullDecision.Keep, ReportMerge.pullDecision(dirtyLocal, newerServer))
        val sameServer = canonical(updatedAt = 500L, serverUpdatedAt = 100L)
        assertSame(PullDecision.Keep, ReportMerge.pullDecision(dirtyLocal, sameServer))
    }

    @Test
    fun `clean local takes a newer server version`() {
        val cleanLocal = local(canonical(updatedAt = 500L, serverUpdatedAt = 100L), dirty = false)
        val newerServer = canonical(updatedAt = 700L, serverUpdatedAt = 200L)
        val decision = ReportMerge.pullDecision(cleanLocal, newerServer)
        assertTrue(decision is PullDecision.Replace)
        assertSame(newerServer, (decision as PullDecision.Replace).report)
    }

    @Test
    fun `clean local keeps its version when the server is the same or older`() {
        val cleanLocal = local(canonical(updatedAt = 500L, serverUpdatedAt = 200L), dirty = false)
        assertEquals(PullDecision.Keep, ReportMerge.pullDecision(cleanLocal, canonical(updatedAt = 500L, serverUpdatedAt = 200L)))
        assertEquals(PullDecision.Keep, ReportMerge.pullDecision(cleanLocal, canonical(updatedAt = 500L, serverUpdatedAt = 100L)))
        assertEquals(PullDecision.Keep, ReportMerge.pullDecision(cleanLocal, canonical(updatedAt = 100L, serverUpdatedAt = null)))
    }

    @Test
    fun `clean local without a server marker adopts the server version`() {
        val cleanLocal = local(canonical(updatedAt = 500L, serverUpdatedAt = null), dirty = false)
        val server = canonical(updatedAt = 500L, serverUpdatedAt = 1L)
        val decision = ReportMerge.pullDecision(cleanLocal, server)
        assertTrue(decision is PullDecision.Replace)
        assertSame(server, (decision as PullDecision.Replace).report)
    }

    // ---- LWW sequences ----------------------------------------------------------------

    @Test
    fun `full LWW sequence dirty wins push stale clean then newer pull wins`() {
        var localRow = local(canonical(updatedAt = 500L, serverUpdatedAt = 100L), dirty = true)
        // 1. Server moved ahead while we were offline, but dirty local wins on pull.
        val serverAt300 = canonical(updatedAt = 900L, serverUpdatedAt = 300L)
        assertEquals(PullDecision.Keep, ReportMerge.pullDecision(localRow, serverAt300))
        // 2. Our push is stale: server canonical wins and local becomes clean.
        val stale = ReportMerge.pushDecision(localRow, snapshotUpdatedAt = 500L, outcome = SaveOutcome.Stale(serverAt300))
        localRow = local((stale as PushDecision.MarkClean).report, dirty = false)
        assertEquals(300L, localRow.report.serverUpdatedAt)
        // 3. Pull of the same server version does nothing.
        assertEquals(PullDecision.Keep, ReportMerge.pullDecision(localRow, serverAt300))
        // 4. Another device saves later: the newer server version replaces the clean local.
        val serverAt400 = canonical(updatedAt = 1_000L, serverUpdatedAt = 400L)
        val replace = ReportMerge.pullDecision(localRow, serverAt400)
        assertTrue(replace is PullDecision.Replace)
        localRow = local((replace as PullDecision.Replace).report, dirty = false)
        assertEquals(400L, localRow.report.serverUpdatedAt)
        // 5. A new local edit makes it dirty again; an even newer server pull must not clobber it.
        localRow = localRow.copy(report = localRow.report.copy(updatedAt = 1_100L), dirty = true)
        assertEquals(PullDecision.Keep, ReportMerge.pullDecision(localRow, canonical(updatedAt = 1_200L, serverUpdatedAt = 500L)))
        // 6. After a clean push, the server canonical becomes the clean local state.
        val fresh = canonical(updatedAt = 1_100L, serverUpdatedAt = 600L)
        val pushed = ReportMerge.pushDecision(localRow, snapshotUpdatedAt = 1_100L, outcome = SaveOutcome.Accepted(fresh))
        localRow = local((pushed as PushDecision.MarkClean).report, dirty = false)
        assertEquals(1_100L, localRow.report.updatedAt)
        assertEquals(600L, localRow.report.serverUpdatedAt)
    }
}
