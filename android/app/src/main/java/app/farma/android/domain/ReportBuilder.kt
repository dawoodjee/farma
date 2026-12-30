package app.farma.android.domain

import app.farma.android.data.Categories
import app.farma.android.data.EventTypes
import app.farma.android.data.Farm
import app.farma.android.data.Feeding
import app.farma.android.data.Item
import app.farma.android.data.Livestock
import app.farma.android.data.LivestockEvent
import app.farma.android.data.Operation
import app.farma.android.data.OperationStatus
import app.farma.android.data.Sample
import app.farma.android.data.Species
import app.farma.android.data.StockMove
import app.farma.android.data.Treatment

enum class AlertKind { LOW_STOCK, TASK, FOLLOW_UP, WITHDRAWAL }

data class FarmAlert(
    val kind: AlertKind,
    val title: String,
    val detail: String,
    val refId: String = ""
)

object ReportBuilder {

    fun stockBalances(moves: List<StockMove>, asOf: String? = null): Map<String, Double> {
        val out = HashMap<String, Double>()
        for (move in moves) {
            if (move.farmId.isBlank()) continue
            if (asOf != null && move.date > asOf) continue
            out[move.itemId] = (out[move.itemId] ?: 0.0) + move.delta
        }
        return out
    }

    fun lowStock(items: List<Item>, balances: Map<String, Double>): List<Pair<Item, Double>> =
        items.filter { !it.archived }
            .map { it to (balances[it.id] ?: 0.0) }
            .filter { (item, balance) -> balance < 0.0 || (item.reorderLevel > 0.0 && balance <= item.reorderLevel) }
            .sortedWith(compareBy<Pair<Item, Double>> { Categories.ALL.indexOf(it.first.category).let { i -> if (i < 0) 99 else i } }.thenBy { it.first.name.lowercase() })

    fun alerts(
        items: List<Item>,
        moves: List<StockMove>,
        operations: List<Operation>,
        treatments: List<Treatment>,
        asOf: String
    ): List<FarmAlert> {
        val out = ArrayList<FarmAlert>()
        val balances = stockBalances(moves, asOf)

        lowStock(items, balances).forEach { (item, qty) ->
            val onHand = "${Numbers.qty(qty)} ${item.unit} on hand"
            val reorder = if (item.reorderLevel > 0) " · reorder at ${Numbers.qty(item.reorderLevel)}" else ""
            out += FarmAlert(AlertKind.LOW_STOCK, "Low stock: ${item.name}", "$onHand$reorder", item.id)
        }

        operations.filter { it.status == OperationStatus.PENDING && it.date <= asOf }
            .sortedWith(compareBy<Operation> { it.date }.thenBy { it.activity })
            .forEach { op ->
                val overdue = op.date < asOf
                out += FarmAlert(
                    AlertKind.TASK,
                    if (overdue) "Overdue: ${op.activity}" else "Due today: ${op.activity}",
                    "${op.scopeLabel} · ${Dates.display(op.date)}",
                    op.id
                )
            }

        treatments.filter { it.followUpDue && it.followUpDate <= asOf }
            .sortedBy { it.followUpDate }
            .forEach { tx ->
                val overdue = tx.followUpDate < asOf
                out += FarmAlert(
                    AlertKind.FOLLOW_UP,
                    if (overdue) "Follow-up overdue: ${tx.scopeLabel}" else "Follow-up due: ${tx.scopeLabel}",
                    "${tx.diagnosis} · due ${Dates.display(tx.followUpDate)}",
                    tx.id
                )
            }

        treatments.filter { it.withdrawalDays > 0 && it.withdrawalEndDate.isNotBlank() && it.date <= asOf && it.withdrawalEndDate >= asOf }
            .sortedBy { it.withdrawalEndDate }
            .forEach { tx ->
                out += FarmAlert(
                    AlertKind.WITHDRAWAL,
                    "Withdrawal: ${tx.scopeLabel}",
                    "Meat safe from ${Dates.display(tx.withdrawalEndDate)}",
                    tx.id
                )
            }
        return out
    }

    fun dailyReport(
        farm: Farm,
        date: String,
        livestock: List<Livestock>,
        events: List<LivestockEvent>,
        items: List<Item>,
        moves: List<StockMove>,
        feedings: List<Feeding>,
        operations: List<Operation>,
        treatments: List<Treatment>,
        includeAlerts: Boolean = true,
        includeSignature: Boolean = true
    ): String {
        val sb = StringBuilder()
        sb.append("FARMA DAILY REPORT\n")
        sb.append(farm.name.trim().ifBlank { "Farma" }).append("\n")
        sb.append(Dates.display(date)).append("\n")

        sb.append("\nLIVESTOCK COUNT\n\n")
        val active = livestock.filter { !it.archived }
        val bySpecies = LinkedHashMap<String, Int>()
        Species.ORDER.forEach { sp -> if (active.any { it.species == sp }) bySpecies[sp] = active.filter { it.species == sp }.sumOf { it.count } }
        active.map { it.species }.filter { it !in bySpecies }.distinct().sorted().forEach { sp ->
            bySpecies[sp] = active.filter { it.species == sp }.sumOf { it.count }
        }
        if (bySpecies.isEmpty()) {
            sb.append("No livestock recorded yet\n")
        } else {
            bySpecies.forEach { (sp, count) -> sb.append(sp).append(": ").append(count).append("\n") }
        }

        sb.append("\n")
        fun eventTotal(type: String): Int = events.filter { it.date == date && it.type == type }.sumOf { it.count }
        sb.append("Births: ").append(eventTotal(EventTypes.BIRTH)).append("\n")
        sb.append("Mortality: ").append(eventTotal(EventTypes.MORTALITY)).append("\n")
        sb.append("Sold: ").append(eventTotal(EventTypes.SOLD)).append("\n")
        sb.append("Culled: ").append(eventTotal(EventTypes.CULLED)).append("\n")

        val feedItems = items.filter { !it.archived && it.category == Categories.FEED }
        val balances = stockBalances(moves, date)
        val feedUnitIsBag = feedItems.all { it.unit.equals("Bag", ignoreCase = true) }

        sb.append("\nFEED BALANCE\n\n")
        if (feedItems.isEmpty()) {
            sb.append("No feed items yet\n")
        } else {
            feedItems.forEach { item ->
                sb.append(item.name).append(": ").append(Numbers.qty(balances[item.id] ?: 0.0))
                if (!feedUnitIsBag) sb.append(" ").append(item.unit)
                sb.append("\n")
            }
        }

        val todayFeedings = feedings.filter { it.date == date }
        val usedIds = LinkedHashSet<String>()
        feedItems.forEach { usedIds += it.id }
        todayFeedings.forEach { if (it.feedItemId !in usedIds) usedIds += it.feedItemId }
        val usedAllBag = usedIds.all { id ->
            val item = items.firstOrNull { it.id == id }
            val feeding = todayFeedings.firstOrNull { it.feedItemId == id }
            (item?.unit ?: feeding?.unit ?: "Bag").equals("Bag", ignoreCase = true)
        }
        sb.append("\n").append(if (usedAllBag) "FEED BAGS USED TODAY" else "FEED USED TODAY").append("\n\n")
        if (usedIds.isEmpty()) {
            sb.append("No feed items yet\n")
        } else {
            usedIds.forEach { id ->
                val item = items.firstOrNull { it.id == id }
                val feeding = todayFeedings.firstOrNull { it.feedItemId == id }
                val name = item?.name ?: feeding?.feedItemName ?: "Feed"
                val qty = todayFeedings.filter { it.feedItemId == id }.sumOf { it.qty }
                val unit = item?.unit ?: feeding?.unit ?: "Bag"
                sb.append(name).append(": ").append(Numbers.qty(qty))
                if (!usedAllBag) sb.append(" ").append(unit)
                sb.append("\n")
            }
        }

        if (includeAlerts) {
            val alerts = alerts(items, moves, operations, treatments, date)
            if (alerts.isNotEmpty()) {
                sb.append("\nATTENTION\n\n")
                alerts.forEach { sb.append("- ").append(it.title).append(" — ").append(it.detail).append("\n") }
            }
        }
        if (includeSignature) {
            sb.append("\n— Recorded with Farma\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun stockReport(farm: Farm, items: List<Item>, moves: List<StockMove>, date: String): String {
        val sb = StringBuilder()
        sb.append("FARMA STOCK REPORT\n").append(farm.name.trim().ifBlank { "Farma" }).append("\n")
        sb.append(Dates.display(date)).append("\n")
        val active = items.filter { !it.archived }
        val balances = stockBalances(moves, date)
        if (active.isEmpty()) {
            sb.append("\nNo stock items yet\n")
            return sb.append("\n— Recorded with Farma\n").toString()
        }
        Categories.ALL.forEach { category ->
            val catItems = active.filter { it.category == category }.sortedBy { it.name.lowercase() }
            if (catItems.isNotEmpty()) {
                sb.append("\n").append(category.uppercase()).append("\n\n")
                catItems.forEach { item ->
                    val balance = balances[item.id] ?: 0.0
                    sb.append(item.name).append(": ").append(Numbers.qty(balance)).append(" ").append(item.unit)
                    if (balance < 0.0 || (item.reorderLevel > 0.0 && balance <= item.reorderLevel)) {
                        sb.append("  (LOW")
                        if (item.reorderLevel > 0.0) sb.append(" · reorder at ${Numbers.qty(item.reorderLevel)}")
                        sb.append(")")
                    }
                    if (item.expiryDate.isNotBlank()) sb.append("  · expires ${Dates.display(item.expiryDate)}")
                    if (item.batchNo.isNotBlank()) sb.append("  · batch ${item.batchNo}")
                    sb.append("\n")
                }
            }
        }
        return sb.append("\n— Recorded with Farma\n").toString()
    }

    fun healthReport(farm: Farm, treatments: List<Treatment>, date: String): String {
        val sb = StringBuilder()
        sb.append("FARMA HEALTH REPORT\n").append(farm.name.trim().ifBlank { "Farma" }).append("\n")
        sb.append(Dates.display(date)).append("\n")
        if (treatments.isEmpty()) {
            sb.append("\nNo treatments recorded yet\n")
            return sb.append("\n— Recorded with Farma\n").toString()
        }
        val followUps = treatments.filter { it.followUpDue && it.followUpDate <= date }.sortedBy { it.followUpDate }
        if (followUps.isNotEmpty()) {
            sb.append("\nFOLLOW-UPS DUE\n\n")
            followUps.forEach { tx ->
                sb.append("- ").append(tx.scopeLabel).append(" · ").append(tx.diagnosis)
                sb.append(" · due ").append(Dates.display(tx.followUpDate)).append("\n")
            }
        }
        val withdrawals = treatments
            .filter { it.withdrawalDays > 0 && it.withdrawalEndDate.isNotBlank() && it.date <= date && it.withdrawalEndDate >= date }
            .sortedBy { it.withdrawalEndDate }
        if (withdrawals.isNotEmpty()) {
            sb.append("\nACTIVE WITHDRAWALS\n\n")
            withdrawals.forEach { tx ->
                sb.append("- ").append(tx.scopeLabel).append(": meat safe from ").append(Dates.display(tx.withdrawalEndDate)).append("\n")
            }
        }
        sb.append("\nRECENT TREATMENTS\n\n")
        treatments.sortedWith(compareByDescending<Treatment> { it.date }.thenByDescending { it.createdAt }).take(30).forEach { tx ->
            sb.append("- ").append(Dates.display(tx.date)).append(" · ").append(tx.scopeLabel).append(" · ").append(tx.diagnosis)
            if (tx.medicineName.isNotBlank()) {
                sb.append(" · ").append(tx.medicineName).append(" ").append(Numbers.qty(tx.qtyUsed)).append(" ").append(tx.unit)
                if (tx.doseNote.isNotBlank()) sb.append(" (").append(tx.doseNote).append(")")
            }
            if (tx.followUpDate.isNotBlank()) {
                sb.append(" · follow-up ").append(Dates.display(tx.followUpDate))
                if (tx.followUpDone) sb.append(" (done)")
            }
            sb.append("\n")
        }
        return sb.append("\n— Recorded with Farma\n").toString()
    }

    fun activitiesReport(farm: Farm, operations: List<Operation>, date: String): String {
        val sb = StringBuilder()
        sb.append("FARMA ACTIVITY REPORT\n").append(farm.name.trim().ifBlank { "Farma" }).append("\n")
        sb.append(Dates.display(date)).append("\n")
        val pending = operations.filter { it.status == OperationStatus.PENDING }
        val overdue = pending.filter { it.date < date }.sortedBy { it.date }
        val today = pending.filter { it.date == date }.sortedBy { it.activity }
        val soonLimit = Dates.addDays(date, 14)
        val soon = pending.filter { it.date > date && it.date <= soonLimit }.sortedWith(compareBy<Operation> { it.date }.thenBy { it.activity })
        val doneCutoff = Dates.addDays(date, -7)
        val done = operations.filter { it.status == OperationStatus.DONE && (it.completedAt.ifBlank { it.date }) >= doneCutoff }
            .sortedWith(compareByDescending<Operation> { it.completedAt.ifBlank { it.date } }.thenBy { it.activity })
        if (pending.isEmpty() && done.isEmpty()) {
            sb.append("\nNo activities planned yet\n")
            return sb.append("\n— Recorded with Farma\n").toString()
        }
        fun section(title: String, list: List<Operation>, datePrefix: Boolean = true, suffix: String = "") {
            if (list.isEmpty()) return
            sb.append("\n").append(title).append("\n\n")
            list.forEach { op ->
                sb.append("- ")
                if (datePrefix) sb.append(Dates.display(op.date)).append(" · ")
                sb.append(op.activity).append(" · ").append(op.scopeLabel)
                if (suffix.isNotEmpty()) sb.append(" (").append(suffix).append(")")
                sb.append("\n")
            }
        }
        section("OVERDUE", overdue, suffix = "overdue")
        section("DUE TODAY", today, datePrefix = false)
        section("NEXT 14 DAYS", soon)
        section("DONE IN THE LAST 7 DAYS", done)
        return sb.append("\n— Recorded with Farma\n").toString()
    }

    fun samplesReport(farm: Farm, samples: List<Sample>, date: String): String {
        val sb = StringBuilder()
        sb.append("FARMA WEIGH-IN & SAMPLE REPORT\n").append(farm.name.trim().ifBlank { "Farma" }).append("\n")
        sb.append(Dates.display(date)).append("\n")
        if (samples.isEmpty()) {
            sb.append("\nNo samples recorded yet\n")
            return sb.append("\n— Recorded with Farma\n").toString()
        }
        sb.append("\n")
        samples.sortedWith(compareByDescending<Sample> { it.date }.thenByDescending { it.createdAt }).forEach { s ->
            sb.append("- ").append(Dates.display(s.date)).append(" · ").append(s.scopeLabel).append(" · ").append(s.type)
            when (s.type) {
                "Weigh-in" -> {
                    if (s.avgWeight != null) sb.append(": ").append(Numbers.qty(s.avgWeight)).append(" kg avg")
                    if (s.sampleCount > 0) sb.append(" (n=").append(s.sampleCount).append(")")
                }
                "Feed sample" -> if (s.description.isNotBlank()) sb.append(": ").append(s.description)
                else -> if (s.description.isNotBlank()) sb.append(": ").append(s.description)
            }
            if (s.note.isNotBlank()) sb.append(" · ").append(s.note)
            sb.append("\n")
        }
        return sb.append("\n— Recorded with Farma\n").toString()
    }
}
