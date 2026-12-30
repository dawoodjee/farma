package app.farma.android.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

object Dates {
    private val display = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.US)
    private val shortDisplay = DateTimeFormatter.ofPattern("dd MMM", Locale.US)
    private val monthLabel = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
    private val longLabel = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.US)
    private val stamp = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.US)

    fun today(): String = LocalDate.now().toString()

    fun parse(iso: String): LocalDate? = try {
        if (iso.isBlank()) null else LocalDate.parse(iso.take(10))
    } catch (_: DateTimeParseException) {
        null
    }

    fun addDays(iso: String, days: Long): String =
        (parse(iso) ?: LocalDate.now()).plusDays(days).toString()

    fun display(iso: String): String = parse(iso)?.format(display) ?: iso

    fun short(iso: String): String = parse(iso)?.format(shortDisplay) ?: iso

    fun monthTitle(iso: String): String = parse(iso)?.format(monthLabel) ?: iso

    fun long(iso: String): String = parse(iso)?.format(longLabel) ?: iso

    fun timestamp(ms: Long): String =
        if (ms <= 0L) "never" else LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(stamp)

    fun dayOfMonth(iso: String): Int = parse(iso)?.dayOfMonth ?: 1

    fun daysBetween(fromIso: String, toIso: String): Long {
        val a = parse(fromIso) ?: return 0
        val b = parse(toIso) ?: return 0
        return java.time.temporal.ChronoUnit.DAYS.between(a, b)
    }
}

object Numbers {
    /** Compact, unambiguous quantity text for both screens and WhatsApp reports. */
    fun qty(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "0"
        val rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        if (rounded.compareTo(BigDecimal.ZERO) == 0) return "0"
        return rounded.toPlainString()
    }

    fun parse(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }

    fun round2(value: Double): Double =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    fun money(value: Double, currency: String): String =
        "$currency ${qty(value)}"
}

fun Double.orZero(): Double = if (this.isNaN() || this.isInfinite()) 0.0 else this
