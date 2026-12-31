package app.farma.android.domain

import app.farma.android.data.Report

/**
 * Builds the WhatsApp-ready daily report in the familiar Farma layout (see README):
 *
 * ```
 * FARMA DAILY REPORT
 * Sample Farm
 * 30/12/2026
 *
 * LIVESTOCK COUNT
 *
 * Pig: 649
 * ...
 *
 * Births: 0
 * Mortality: 0
 * Sold: 0
 * Culled: 2
 *
 * FEED BALANCE
 *
 * Maize: 0
 * ...
 *
 * FEED BAGS USED TODAY
 *
 * Maize: 4
 * ...
 *
 * — Recorded with Farma
 * ```
 *
 * Row order is the user's order. Numbers are compact (0, 4, 0.5, 0.25). The signature is
 * always included. Feeds are in bags, which the "FEED BAGS USED TODAY" heading makes clear.
 */
object ReportFormatter {
    fun format(report: Report): String {
        val sb = StringBuilder()
        sb.append("FARMA DAILY REPORT\n")
        sb.append(report.farmName.trim().ifBlank { "Farma" }).append('\n')
        sb.append(Dates.display(report.reportDate)).append('\n')

        sb.append("\nLIVESTOCK COUNT\n\n")
        report.livestock.forEach { row ->
            sb.append(row.species.trim()).append(": ").append(row.count).append('\n')
        }

        sb.append('\n')
        sb.append("Births: ").append(report.events.births).append('\n')
        sb.append("Mortality: ").append(report.events.mortality).append('\n')
        sb.append("Sold: ").append(report.events.sold).append('\n')
        sb.append("Culled: ").append(report.events.culled).append('\n')

        sb.append("\nFEED BALANCE\n\n")
        report.feeds.forEach { row ->
            sb.append(row.name.trim()).append(": ").append(Numbers.formatQty(row.balance)).append('\n')
        }

        sb.append("\nFEED BAGS USED TODAY\n\n")
        report.feeds.forEach { row ->
            sb.append(row.name.trim()).append(": ").append(Numbers.formatQty(row.usedToday)).append('\n')
        }

        sb.append("\n— Recorded with Farma\n")
        return sb.toString()
    }
}
