package app.farma.android.domain

import app.farma.android.data.MAX_FEED_QTY

sealed interface FeedUpdate {
    data class Ok(val balance: Double, val used: Double) : FeedUpdate
    data class Error(val message: String) : FeedUpdate
}

/**
 * Bag arithmetic for one feed row. Invariants:
 *  - balance and used_today stay within 0–10,000,000 with at most 2 decimals;
 *  - recording use lowers balance by the same delta;
 *  - a use can never push balance below zero ("add feed first");
 *  - editing "Used today" directly keeps balance + used constant, i.e. it is treated as
 *    recording/undoing use; editing "Left" directly is a stock correction.
 */
object FeedMath {
    const val MAX = MAX_FEED_QTY
    const val LEFT_STEP = 1.0
    const val USED_STEP = 0.5
    private const val EPS = 1e-9

    /** True when a tap on Used + is allowed (there is at least 0.5 bag left). */
    fun canRecordUse(balance: Double): Boolean = balance + EPS >= USED_STEP

    /** "Add feed" (+) on Left: one bag at a time, capped at the contract maximum. */
    fun addLeft(balance: Double, delta: Double = LEFT_STEP): Double =
        Numbers.round2((balance + delta).coerceIn(0.0, MAX))

    /** "Remove" (−) on Left: a correction, never below zero. */
    fun removeLeft(balance: Double, delta: Double = LEFT_STEP): Double =
        Numbers.round2((balance - delta).coerceIn(0.0, MAX))

    /** Used +: lowers Left by the same delta, or refuses when Left cannot cover it. */
    fun recordUse(balance: Double, used: Double, delta: Double = USED_STEP): FeedUpdate {
        if (delta <= 0.0) return FeedUpdate.Ok(balance, used)
        if (balance + EPS < delta) {
            return FeedUpdate.Error("Add feed to Left first — only ${Numbers.formatQty(balance)} left.")
        }
        val newBalance = Numbers.round2(balance - delta)
        val newUsed = Numbers.round2(used + delta)
        if (newUsed > MAX + EPS) return FeedUpdate.Error("Used today cannot go above 10,000,000 bags.")
        return FeedUpdate.Ok(newBalance.coerceAtLeast(0.0), newUsed.coerceAtMost(MAX))
    }

    /** Used −: undoes a use, giving the same delta back to Left. Never below zero used. */
    fun undoUse(balance: Double, used: Double, delta: Double = USED_STEP): FeedUpdate {
        if (delta <= 0.0 || used + EPS < delta) return FeedUpdate.Ok(balance, used)
        val newUsed = Numbers.round2(used - delta)
        val newBalance = Numbers.round2((balance + delta).coerceAtMost(MAX))
        return FeedUpdate.Ok(newBalance, newUsed.coerceAtLeast(0.0))
    }

    /** Direct edit of "Used today": balance + used stays constant; cannot make Left negative. */
    fun setUsed(balance: Double, used: Double, newUsed: Double): FeedUpdate {
        if (!Numbers.isValidQty(newUsed)) return FeedUpdate.Error("Use a number from 0 to 10,000,000 with at most 2 decimals.")
        val delta = Numbers.round2(newUsed - used)
        val newBalance = Numbers.round2(balance - delta)
        if (newBalance < -EPS) return FeedUpdate.Error("Not enough feed left — add feed to Left first.")
        if (newBalance > MAX + EPS) return FeedUpdate.Error("Left would go above 10,000,000 bags — reduce Left first.")
        return FeedUpdate.Ok(newBalance.coerceIn(0.0, MAX), newUsed)
    }

    /** Direct edit of "Left": a stock correction; Used today is unchanged. */
    fun setLeft(used: Double, newBalance: Double): FeedUpdate {
        if (!Numbers.isValidQty(newBalance)) return FeedUpdate.Error("Use a number from 0 to 10,000,000 with at most 2 decimals.")
        return FeedUpdate.Ok(newBalance, used)
    }
}
