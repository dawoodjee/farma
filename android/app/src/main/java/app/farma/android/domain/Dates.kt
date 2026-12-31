package app.farma.android.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Report dates are local calendar days in ISO form (`YYYY-MM-DD`); the report shows `dd/MM/yyyy`. */
object Dates {
    val MIN_DATE: LocalDate = LocalDate.of(2000, 1, 1)
    private val ISO_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val DISPLAY = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

    fun today(): LocalDate = LocalDate.now()

    fun todayIso(): String = today().toString()

    /** Strictly parses a real `YYYY-MM-DD` calendar date; null for anything else. */
    fun parse(iso: String): LocalDate? {
        if (!ISO_PATTERN.matches(iso)) return null
        return try {
            LocalDate.parse(iso)
        } catch (_: Exception) {
            null
        }
    }

    fun isReal(iso: String): Boolean = parse(iso) != null

    /** `2026-12-30` -> `30/12/2026`. Returns the input unchanged if it is not a date. */
    fun display(iso: String): String = parse(iso)?.format(DISPLAY) ?: iso

    fun addDays(iso: String, days: Long): String {
        val date = parse(iso) ?: return iso
        return date.plusDays(days).toString()
    }

    fun caption(iso: String, today: LocalDate = today()): String {
        val date = parse(iso) ?: return ""
        return when (date) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        }
    }
}
