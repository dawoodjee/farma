package app.farma.android.domain

import app.farma.android.data.MAX_COUNT
import app.farma.android.data.MAX_FEED_QTY
import java.math.BigDecimal
import kotlin.math.abs

/** Formatting and numeric-rule helpers shared by the editor, the validator and the report. */
object Numbers {
    fun round2(value: Double): Double {
        if (!value.isFinite()) return value
        return Math.round(value * 100.0) / 100.0
    }

    /**
     * True when the value has at most 2 decimal places. Uses the shortest decimal
     * representation of the Double so `1.001` is rejected and `0.1` is accepted, matching
     * the contract's "at most 2 decimal places" rule.
     */
    fun hasAtMostTwoDecimals(value: Double): Boolean {
        if (!value.isFinite()) return false
        return try {
            BigDecimal.valueOf(value).stripTrailingZeros().scale() <= 2
        } catch (_: Exception) {
            false
        }
    }

    /** Compact report number: 0, 4, 0.5, 0.25 — never trailing zeros, at most 2 decimals. */
    fun formatQty(value: Double): String {
        if (!value.isFinite()) return "0"
        val cents = Math.round(round2(value) * 100.0)
        val negative = cents < 0
        val absCents = abs(cents)
        val whole = absCents / 100
        val rem = (absCents % 100).toInt()
        val sign = if (negative) "-" else ""
        return when {
            rem == 0 -> "$sign$whole"
            rem % 10 == 0 -> "$sign$whole.${rem / 10}"
            else -> "$sign$whole.${rem.toString().padStart(2, '0')}"
        }
    }

    /** Contract rule for `balance` / `used_today`: number 0–10,000,000 with at most 2 decimals. */
    fun isValidQty(value: Double): Boolean =
        value.isFinite() && value >= 0.0 && value <= MAX_FEED_QTY && hasAtMostTwoDecimals(value)
}

sealed interface CountParse {
    data class Ok(val value: Int) : CountParse
    data class Error(val message: String) : CountParse
}

sealed interface QtyParse {
    data class Ok(val value: Double) : QtyParse
    data class Error(val message: String) : QtyParse
}

/** Parses text typed into a value dialog; messages are shown inline next to the field. */
object InputRules {
    private val INTEGER = Regex("^\\d+$")
    private val DECIMAL = Regex("^(\\d+(\\.\\d*)?|\\.\\d+)$")

    fun parseCount(raw: String): CountParse {
        val s = raw.trim()
        if (s.isEmpty()) return CountParse.Error("Enter a number.")
        if (!INTEGER.matches(s)) return CountParse.Error("Enter a whole number from 0 to 1,000,000.")
        val value = s.toLongOrNull() ?: return CountParse.Error("The maximum is 1,000,000.")
        if (value > MAX_COUNT) return CountParse.Error("The maximum is 1,000,000.")
        return CountParse.Ok(value.toInt())
    }

    fun parseQty(raw: String): QtyParse {
        val s = raw.trim()
        if (s.isEmpty()) return QtyParse.Error("Enter a number.")
        if (!DECIMAL.matches(s)) return QtyParse.Error("Enter a number from 0 to 10,000,000.")
        val value = s.toDoubleOrNull() ?: return QtyParse.Error("Enter a number from 0 to 10,000,000.")
        if (!value.isFinite()) return QtyParse.Error("Enter a number from 0 to 10,000,000.")
        if (value > MAX_FEED_QTY) return QtyParse.Error("The maximum is 10,000,000.")
        if (!Numbers.hasAtMostTwoDecimals(value)) return QtyParse.Error("Use at most 2 decimal places.")
        return QtyParse.Ok(Numbers.round2(value))
    }
}
