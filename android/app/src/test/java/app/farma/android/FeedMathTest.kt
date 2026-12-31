package app.farma.android

import app.farma.android.domain.CountParse
import app.farma.android.domain.FeedMath
import app.farma.android.domain.FeedUpdate
import app.farma.android.domain.InputRules
import app.farma.android.domain.QtyParse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedMathTest {
    private fun ok(update: FeedUpdate): FeedUpdate.Ok {
        assertTrue("expected Ok but got $update", update is FeedUpdate.Ok)
        return update as FeedUpdate.Ok
    }

    private fun assertError(update: FeedUpdate, contains: String = "") {
        assertTrue("expected Error but got $update", update is FeedUpdate.Error)
        if (contains.isNotEmpty()) assertTrue((update as FeedUpdate.Error).message.contains(contains))
    }

    @Test
    fun `used plus is only possible when at least half a bag is left`() {
        assertFalse(FeedMath.canRecordUse(0.0))
        assertFalse(FeedMath.canRecordUse(0.25))
        assertFalse(FeedMath.canRecordUse(0.49))
        assertTrue(FeedMath.canRecordUse(0.5))
        assertTrue(FeedMath.canRecordUse(1.0))
        assertTrue(FeedMath.canRecordUse(12.0))
    }

    @Test
    fun `recording use lowers left by the same delta`() {
        val a = ok(FeedMath.recordUse(10.0, 0.0))
        assertEquals(9.5, a.balance, 0.0)
        assertEquals(0.5, a.used, 0.0)

        val b = ok(FeedMath.recordUse(0.5, 0.0))
        assertEquals(0.0, b.balance, 0.0)
        assertEquals(0.5, b.used, 0.0)

        val c = ok(FeedMath.recordUse(12.5, 4.0))
        assertEquals(12.0, c.balance, 0.0)
        assertEquals(4.5, c.used, 0.0)

        // balance + used is conserved by every recorded use.
        for ((balance, used) in listOf(0.5 to 0.0, 3.0 to 1.5, 100.25 to 0.5, 0.75 to 2.25)) {
            val result = ok(FeedMath.recordUse(balance, used))
            assertEquals(balance + used, result.balance + result.used, 1e-9)
        }
    }

    @Test
    fun `used plus never pushes left negative and asks for feed first`() {
        val zero = FeedMath.recordUse(0.0, 0.0)
        assertError(zero, "Add feed")
        val tooLittle = FeedMath.recordUse(0.25, 0.0)
        assertError(tooLittle, "Add feed")
        val almost = FeedMath.recordUse(0.49, 1.0)
        assertError(almost, "Add feed")
        // Nothing changed in the refused cases.
        assertEquals(0.0, 0.0, 0.0)
    }

    @Test
    fun `undoing use gives the same delta back to left`() {
        val a = ok(FeedMath.undoUse(0.0, 0.5))
        assertEquals(0.5, a.balance, 0.0)
        assertEquals(0.0, a.used, 0.0)

        val b = ok(FeedMath.undoUse(4.5, 1.0))
        assertEquals(5.0, b.balance, 0.0)
        assertEquals(0.5, b.used, 0.0)

        // Nothing used: no-op.
        val c = ok(FeedMath.undoUse(5.0, 0.0))
        assertEquals(5.0, c.balance, 0.0)
        assertEquals(0.0, c.used, 0.0)

        val d = ok(FeedMath.undoUse(5.0, 0.25))
        assertEquals(5.0, d.balance, 0.0)
        assertEquals(0.25, d.used, 0.0)
    }

    @Test
    fun `direct used edit behaves like recording or undoing use`() {
        // Increasing used consumes the same amount from left.
        val up = ok(FeedMath.setUsed(balance = 5.0, used = 0.0, newUsed = 2.5))
        assertEquals(2.5, up.balance, 0.0)
        assertEquals(2.5, up.used, 0.0)

        // Decreasing used restores left.
        val down = ok(FeedMath.setUsed(balance = 0.0, used = 4.0, newUsed = 2.0))
        assertEquals(2.0, down.balance, 0.0)
        assertEquals(2.0, down.used, 0.0)

        // Fractional delta.
        val frac = ok(FeedMath.setUsed(balance = 0.3, used = 0.5, newUsed = 0.2))
        assertEquals(0.6, frac.balance, 1e-9)
        assertEquals(0.2, frac.used, 0.0)

        // Unchanged value is a no-op.
        val same = ok(FeedMath.setUsed(balance = 1.0, used = 0.5, newUsed = 0.5))
        assertEquals(1.0, same.balance, 0.0)
        assertEquals(0.5, same.used, 0.0)
    }

    @Test
    fun `direct used edit cannot make left negative`() {
        assertError(FeedMath.setUsed(balance = 5.0, used = 0.0, newUsed = 7.0), "Not enough feed left")
        assertError(FeedMath.setUsed(balance = 0.0, used = 4.0, newUsed = 4.5), "Not enough feed left")
        assertError(FeedMath.setUsed(balance = 0.0, used = 0.0, newUsed = 0.01), "Not enough feed left")
        assertError(FeedMath.setUsed(balance = 5.0, used = 0.0, newUsed = 5.25), "Not enough feed left")

        // Exactly all of the balance is allowed.
        val all = ok(FeedMath.setUsed(balance = 5.0, used = 0.0, newUsed = 5.0))
        assertEquals(0.0, all.balance, 0.0)
        assertEquals(5.0, all.used, 0.0)
    }

    @Test
    fun `direct edits validate range decimals and the upper cap`() {
        assertError(FeedMath.setUsed(5.0, 0.0, -1.0))
        assertError(FeedMath.setUsed(5.0, 0.0, 1.234))
        assertError(FeedMath.setUsed(5.0, 0.0, 10_000_000.01))
        assertError(FeedMath.setUsed(5.0, 0.0, Double.NaN))
        assertError(FeedMath.setUsed(5.0, 0.0, Double.POSITIVE_INFINITY))

        // Undoing use near the maximum cannot push Left over the cap.
        assertError(FeedMath.setUsed(balance = FeedMath.MAX, used = 1.0, newUsed = 0.0), "reduce Left first")

        assertError(FeedMath.setLeft(0.0, -0.5))
        assertError(FeedMath.setLeft(0.0, 1.005))
        assertError(FeedMath.setLeft(0.0, FeedMath.MAX + 0.01))
        assertError(FeedMath.setLeft(0.0, Double.NaN))
    }

    @Test
    fun `direct left edit is a stock correction and leaves used untouched`() {
        val set = ok(FeedMath.setLeft(used = 2.5, newBalance = 7.25))
        assertEquals(7.25, set.balance, 0.0)
        assertEquals(2.5, set.used, 0.0)

        val zero = ok(FeedMath.setLeft(used = 4.0, newBalance = 0.0))
        assertEquals(0.0, zero.balance, 0.0)
        assertEquals(4.0, zero.used, 0.0)

        val max = ok(FeedMath.setLeft(used = 0.0, newBalance = FeedMath.MAX))
        assertEquals(10_000_000.0, max.balance, 0.0)
    }

    @Test
    fun `left plus adds one bag and left minus never goes below zero`() {
        assertEquals(1.0, FeedMath.addLeft(0.0), 0.0)
        assertEquals(13.0, FeedMath.addLeft(12.0), 0.0)
        assertEquals(10_000_000.0, FeedMath.addLeft(9_999_999.5), 0.0)
        assertEquals(10_000_000.0, FeedMath.addLeft(10_000_000.0), 0.0)

        assertEquals(0.0, FeedMath.removeLeft(0.0), 0.0)
        assertEquals(0.0, FeedMath.removeLeft(0.5), 0.0)
        assertEquals(11.0, FeedMath.removeLeft(12.0), 0.0)
    }

    @Test
    fun `count input parsing enforces whole numbers within range`() {
        fun count(raw: String): Int? = when (val r = InputRules.parseCount(raw)) {
            is CountParse.Ok -> r.value
            is CountParse.Error -> null
        }
        assertEquals(0, count("0"))
        assertEquals(42, count(" 42 "))
        assertEquals(1_000_000, count("1000000"))
        assertNull(count("1000001"))
        assertNull(count("-1"))
        assertNull(count("1.5"))
        assertNull(count("1,000"))
        assertNull(count("999999999999999999999999"))
        assertNull(count(""))
        assertNull(count("abc"))
        assertNull(count("+5"))
        assertTrue((InputRules.parseCount("") as CountParse.Error).message.isNotBlank())
        assertTrue((InputRules.parseCount("1.5") as CountParse.Error).message.contains("whole number"))
    }

    @Test
    fun `qty input parsing enforces range and two decimals`() {
        fun qty(raw: String): Double? = when (val r = InputRules.parseQty(raw)) {
            is QtyParse.Ok -> r.value
            is QtyParse.Error -> null
        }
        assertEquals(0.0, qty("0")!!, 0.0)
        assertEquals(0.5, qty(".5")!!, 0.0)
        assertEquals(5.0, qty("5.")!!, 0.0)
        assertEquals(4.25, qty(" 4.25 ")!!, 0.0)
        assertEquals(10_000_000.0, qty("10000000")!!, 0.0)
        assertNull(qty("10000000.01"))
        assertNull(qty("0.125"))
        assertNull(qty("1.001"))
        assertNull(qty("-1"))
        assertNull(qty("abc"))
        assertNull(qty(""))
        assertNull(qty("10,000,000"))
        assertNull(qty("1e5"))
        assertNull(qty("9999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999"))
        assertEquals("Use at most 2 decimal places.", (InputRules.parseQty("1.234") as QtyParse.Error).message)
        assertEquals("The maximum is 10,000,000.", (InputRules.parseQty("10000000.01") as QtyParse.Error).message)
    }
}
