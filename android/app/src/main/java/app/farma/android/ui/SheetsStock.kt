package app.farma.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Categories
import app.farma.android.data.Ids
import app.farma.android.data.Item
import app.farma.android.data.Units
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers

private fun defaultUnit(category: String): String = when (category) {
    Categories.FEED -> "Bag"
    Categories.MEDICINE -> "Bottle"
    Categories.CHEMICAL -> "Litre"
    Categories.SEED -> "kg"
    Categories.PRODUCT -> "Piece"
    else -> "Piece"
}

private fun unitChoices(category: String, current: String): List<String> {
    val base = when (category) {
        Categories.FEED -> listOf("Bag", "kg")
        Categories.MEDICINE -> listOf("Bottle", "Dose", "ml", "kg", "Piece")
        Categories.CHEMICAL -> listOf("Litre", "ml", "kg", "Bottle")
        Categories.SEED -> listOf("kg", "Bag", "Piece")
        Categories.PRODUCT -> listOf("Piece", "kg", "Bag", "Litre")
        else -> Units.SUGGESTED + "ml"
    }
    return if (current.isNotBlank() && current !in base) base + current else base
}

private fun stockPresets(unit: String, includeZero: Boolean): List<Double> {
    val base = if (unit.equals("Bag", true)) listOf(0.5, 1.0, 5.0, 10.0, 25.0, 50.0) else listOf(1.0, 5.0, 10.0, 20.0, 50.0)
    return if (includeZero) listOf(0.0) + base else base
}

@Composable
fun ItemSheet(store: FarmaStore, modal: FarmaModal.ItemSheet, onDismiss: () -> Unit) {
    val farm = store.farm ?: return
    val canRecord = store.canRecord
    val existing = modal.itemId?.let { id -> store.items.firstOrNull { it.id == id } }
    if (existing != null) {
        ExistingItemContent(store, existing, canRecord, onDismiss)
    } else {
        NewItemContent(store, farm.id, modal.category, canRecord, onDismiss)
    }
}

@Composable
private fun NewItemContent(store: FarmaStore, farmId: String, initialCategory: String, canRecord: Boolean, onDismiss: () -> Unit) {
    val category0 = if (initialCategory in Categories.ALL) initialCategory else Categories.FEED
    var category by remember { mutableStateOf(category0) }
    var unit by remember { mutableStateOf(defaultUnit(category0)) }
    var name by remember { mutableStateOf("") }
    var openingQty by remember { mutableStateOf(0.0) }
    var reorderLevel by remember { mutableStateOf(0.0) }
    var batchNo by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf("") }
    var withdrawalDays by remember { mutableStateOf(if (category0 == Categories.MEDICINE || category0 == Categories.CHEMICAL) (store.farm?.defaultWithdrawalDays ?: 0).toDouble() else 0.0) }
    var supplier by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var showMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    FarmaSheet(
        title = "Add stock item", onDismiss = onDismiss,
        subtitle = "Feed, medicine, chemical, seed or product. You can change anything later."
    ) {
        if (!canRecord) {
            InfoBanner("View-only account. Ask the farm lead if you need to add stock items.", tone = BannerTone.WARN)
            SheetActions("Close", onDismiss, onCancel = null)
            return@FarmaSheet
        }
        FieldLabel("What is it?")
        FarmaTextField(name, { name = it; error = "" }, "e.g. Maize, Dewormer, Tomato seed", leading = categoryEmoji(category))
        Spacer(Modifier.height(12.dp))
        FieldLabel("Category")
        ChoiceChips(Categories.ALL, category, { newCategory ->
            category = newCategory
            unit = unitChoices(newCategory, unit).firstOrNull { it == defaultUnit(newCategory) } ?: defaultUnit(newCategory)
            if (newCategory != Categories.MEDICINE && newCategory != Categories.CHEMICAL) withdrawalDays = 0.0
            error = ""
        }, leadingEmoji = { categoryEmoji(it) })
        Spacer(Modifier.height(12.dp))
        FieldLabel("Unit")
        ChoiceChips(unitChoices(category, unit), unit, { unit = it; error = "" })
        Spacer(Modifier.height(12.dp))
        FieldLabel("Opening stock (how much you have now)")
        QtyInput(
            value = openingQty, onChange = { openingQty = it; error = "" }, step = if (unit.equals("Bag", true)) 0.5 else 1.0,
            min = 0.0, unit = unit, presets = stockPresets(unit, includeZero = true)
        )
        Spacer(Modifier.height(12.dp))
        FieldLabel("Remind me to reorder at")
        QtyInput(
            value = reorderLevel, onChange = { reorderLevel = it; error = "" }, step = 1.0, min = 0.0, unit = unit,
            presets = listOf(0.0, 2.0, 5.0, 10.0, 20.0)
        )
        Spacer(Modifier.height(5.dp))
        Text("Set 0 if you do not want a low-stock reminder for this item.", fontSize = 11.sp, color = FarmaColors.Faint)
        Spacer(Modifier.height(10.dp))
        PhotoField(photoPath, { photoPath = it })
        Spacer(Modifier.height(8.dp))
        PresetChip(if (showMore) "Hide extra details" else "＋ Batch, expiry, supplier, notes", onClick = { showMore = !showMore })
        if (showMore) {
            Spacer(Modifier.height(10.dp))
            FieldLabel("Batch number (optional)")
            FarmaTextField(batchNo, { batchNo = it }, "e.g. B-024", leading = "#")
            Spacer(Modifier.height(10.dp))
            DatePickerField("Expiry date (optional)", expiryDate, { expiryDate = it }, allowClear = true)
            Spacer(Modifier.height(10.dp))
            if (category == Categories.MEDICINE || category == Categories.CHEMICAL) {
                FieldLabel("Withdrawal days (optional)")
                QtyInput(
                    value = withdrawalDays, onChange = { withdrawalDays = it }, step = 1.0, min = 0.0, integer = true,
                    unit = "days", presets = listOf(0.0, 7.0, 14.0, 21.0, 28.0)
                )
                Spacer(Modifier.height(4.dp))
                Text("Used to calculate a withdrawal end date when you record a treatment. Follow the product label and your vet.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
                Spacer(Modifier.height(10.dp))
            }
            FieldLabel("Supplier (optional)")
            FarmaTextField(supplier, { supplier = it }, "e.g. local agrovet", leading = "🚚")
            Spacer(Modifier.height(10.dp))
            FieldLabel("Notes (optional)")
            FarmaTextField(notes, { notes = it }, "Storage, dosage or anything useful", singleLine = false, minLines = 2)
        }
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = if (openingQty > 0.0) "Save & add ${Numbers.qty(openingQty)} $unit" else "Save item",
            onPrimary = {
                when {
                    name.isBlank() -> error = "Give this item a name, for example Maize."
                    unit.isBlank() -> error = "Choose a unit."
                    openingQty < 0.0 -> error = "Opening stock cannot be negative."
                    reorderLevel < 0.0 -> error = "Reorder level cannot be negative."
                    else -> {
                        val now = System.currentTimeMillis()
                        val item = Item(
                            id = Ids.newId(), farmId = farmId, name = name.trim(), category = category, unit = unit,
                            reorderLevel = reorderLevel, batchNo = batchNo.trim(), expiryDate = expiryDate,
                            withdrawalDays = if (category == Categories.MEDICINE || category == Categories.CHEMICAL) withdrawalDays.toInt().coerceAtLeast(0) else 0,
                            supplier = supplier.trim(), notes = notes.trim(), photoPath = photoPath, archived = false,
                            createdAt = now, updatedAt = now
                        )
                        val result = store.saveItem(item, openingQty, "Opening stock")
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this item."
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Opening stock is added as the first entry in the stock ledger. After that, stock changes as you feed, treat, mix or add stock.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
    }
}

@Composable
private fun ExistingItemContent(store: FarmaStore, item: Item, canRecord: Boolean, onDismiss: () -> Unit) {
    val balance = store.balances[item.id] ?: 0.0
    val low = isLowStock(balance, item.reorderLevel)
    val badge = stockBadge(balance, item.reorderLevel)
    var mode by remember { mutableStateOf("details") }
    var error by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    // Add / correct stock state
    var stockQty by remember { mutableStateOf(0.0) }
    var stockNote by remember { mutableStateOf("") }
    var direction by remember { mutableStateOf("Remove") }

    // Edit details state
    var name by remember(item.id) { mutableStateOf(item.name) }
    var category by remember(item.id) { mutableStateOf(item.category) }
    var unit by remember(item.id) { mutableStateOf(item.unit) }
    var reorderLevel by remember(item.id) { mutableStateOf(item.reorderLevel) }
    var batchNo by remember(item.id) { mutableStateOf(item.batchNo) }
    var expiryDate by remember(item.id) { mutableStateOf(item.expiryDate) }
    var withdrawalDays by remember(item.id) { mutableStateOf(item.withdrawalDays.toDouble()) }
    var supplier by remember(item.id) { mutableStateOf(item.supplier) }
    var notes by remember(item.id) { mutableStateOf(item.notes) }
    var photoPath by remember(item.id) { mutableStateOf(item.photoPath) }
    var showMore by remember(item.id) { mutableStateOf(item.batchNo.isNotBlank() || item.expiryDate.isNotBlank() || item.supplier.isNotBlank() || item.notes.isNotBlank() || item.withdrawalDays > 0) }

    val moves = store.moves.filter { it.itemId == item.id }.sortedByDescending { it.createdAt }.take(6)

    FarmaSheet(
        title = item.name, onDismiss = onDismiss,
        subtitle = "${item.category} · ${item.unit} · saved on this phone"
    ) {
        FarmaCard(padding = 13.dp, shape = RoundedCornerShape(20.dp), containerColor = if (low) FarmaColors.AmberSoft.copy(alpha = 0.5f) else FarmaColors.Surface, border = if (low) null else FarmaColors.Line) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EmojiBadge(categoryEmoji(item.category), size = 48.dp, background = FarmaColors.Card)
                Column(Modifier.weight(1f)) {
                    Text("Stock on hand", fontSize = 12.sp, color = FarmaColors.Quiet, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(Numbers.qty(balance), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = if (balance < 0.0) FarmaColors.Red else if (low) FarmaColors.Amber else FarmaColors.Ink, lineHeight = 33.sp)
                        Text(item.unit, fontSize = 13.sp, color = FarmaColors.Quiet, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    if (item.reorderLevel > 0.0) {
                        Text("Reorder reminder at ${Numbers.qty(item.reorderLevel)} ${item.unit}", fontSize = 11.sp, color = if (low) FarmaColors.Amber else FarmaColors.Faint, fontWeight = if (low) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
                if (badge != null) StatusBadge(badge, if (balance < 0.0) FarmaColors.RedSoft else FarmaColors.AmberSoft, if (balance < 0.0) FarmaColors.Red else FarmaColors.Amber)
            }
            if (item.batchNo.isNotBlank() || item.expiryDate.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    listOfNotNull(
                        item.batchNo.takeIf { it.isNotBlank() }?.let { "Batch $it" },
                        item.expiryDate.takeIf { it.isNotBlank() }?.let { "Expires ${Dates.display(it)}" }
                    ).joinToString(" · "),
                    fontSize = 12.sp, color = FarmaColors.Quiet
                )
            }
        }
        if (message.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(message, tone = BannerTone.GOOD) }
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }

        if (!canRecord) {
            Spacer(Modifier.height(10.dp))
            InfoBanner("View-only account. Ask the farm lead if you need to change stock.", tone = BannerTone.WARN)
        } else if (mode == "details") {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("Add stock", onClick = { mode = "add"; stockQty = 0.0; stockNote = ""; error = ""; message = "" }, modifier = Modifier.weight(1f))
                SoftButton("Correct stock", onClick = { mode = "correct"; stockQty = 0.0; stockNote = ""; direction = "Remove"; error = ""; message = "" }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            SoftButton("Edit item details", onClick = { mode = "edit"; error = ""; message = "" }, modifier = Modifier.fillMaxWidth())
        } else {
            Spacer(Modifier.height(10.dp))
            PresetChip("‹ Back to item", onClick = { mode = "details"; error = ""; message = "" })
            Spacer(Modifier.height(8.dp))
            when (mode) {
                "add" -> {
                    FieldLabel("How much ${item.name} did you add?")
                    QtyInput(
                        value = stockQty, onChange = { stockQty = it; error = "" }, step = if (item.unit.equals("Bag", true)) 0.5 else 1.0,
                        min = 0.0, unit = item.unit, presets = stockPresets(item.unit, includeZero = false)
                    )
                    Spacer(Modifier.height(12.dp))
                    FieldLabel("Supplier or note (optional)")
                    FarmaTextField(stockNote, { stockNote = it }, "e.g. bought from agrovet", leading = "🚚")
                    Spacer(Modifier.height(10.dp))
                    InfoBanner("Adding stock records a purchase in the ledger. It is not a correction — use Correct stock for mistakes.", tone = BannerTone.INFO)
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Add ${Numbers.qty(stockQty)} ${item.unit} to stock", enabled = stockQty > 0.0, onClick = {
                        if (stockQty <= 0.0) error = "Use + to set how much you added."
                        else {
                            val result = store.addStock(item.id, stockQty, stockNote)
                            if (result.isSuccess) { error = ""; message = "Added ${Numbers.qty(stockQty)} ${item.unit} to ${item.name}."; stockQty = 0.0; stockNote = ""; mode = "details" }
                            else error = result.exceptionOrNull()?.message ?: "Could not add stock."
                        }
                    }, modifier = Modifier.fillMaxWidth())
                }
                "correct" -> {
                    FieldLabel("What needs correcting?")
                    ChoiceChips(listOf("Remove", "Add back"), direction, { direction = it; error = "" })
                    Spacer(Modifier.height(12.dp))
                    FieldLabel("How much?")
                    QtyInput(
                        value = stockQty, onChange = { stockQty = it; error = "" }, step = if (item.unit.equals("Bag", true)) 0.5 else 1.0,
                        min = 0.0, unit = item.unit, presets = stockPresets(item.unit, includeZero = false)
                    )
                    Spacer(Modifier.height(12.dp))
                    FieldLabel("Why? (optional)")
                    FarmaTextField(stockNote, { stockNote = it }, "e.g. used, spilled, count correction", leading = "✏️")
                    Spacer(Modifier.height(10.dp))
                    InfoBanner("Corrections are kept as an adjustment in the ledger, so the stock history stays honest. Use Remove when something was used or lost; Add back when stock was counted higher.", tone = BannerTone.INFO)
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(
                        if (direction == "Remove") "Remove ${Numbers.qty(stockQty)} ${item.unit}" else "Add back ${Numbers.qty(stockQty)} ${item.unit}",
                        enabled = stockQty > 0.0, onClick = {
                            if (stockQty <= 0.0) error = "Use + to set how much to correct."
                            else {
                                val delta = if (direction == "Remove") -stockQty else stockQty
                                val result = store.adjustStock(item.id, delta, stockNote)
                                if (result.isSuccess) { error = ""; message = if (delta < 0) "Removed ${Numbers.qty(stockQty)} ${item.unit} as a correction." else "Added back ${Numbers.qty(stockQty)} ${item.unit} as a correction."; stockQty = 0.0; stockNote = ""; mode = "details" }
                                else error = result.exceptionOrNull()?.message ?: "Could not correct stock."
                            }
                        }, modifier = Modifier.fillMaxWidth()
                    )
                }
                "edit" -> {
                    FieldLabel("Item name")
                    FarmaTextField(name, { name = it; error = "" }, "Item name", leading = categoryEmoji(category))
                    Spacer(Modifier.height(10.dp))
                    FieldLabel("Category")
                    ChoiceChips(Categories.ALL, category, { newCategory ->
                        category = newCategory
                        unit = unitChoices(newCategory, unit).firstOrNull { it == defaultUnit(newCategory) } ?: defaultUnit(newCategory)
                        error = ""
                    }, leadingEmoji = { categoryEmoji(it) })
                    Spacer(Modifier.height(10.dp))
                    FieldLabel("Unit")
                    ChoiceChips(unitChoices(category, unit), unit, { unit = it; error = "" })
                    Spacer(Modifier.height(10.dp))
                    FieldLabel("Remind me to reorder at")
                    QtyInput(
                        value = reorderLevel, onChange = { reorderLevel = it; error = "" }, step = 1.0, min = 0.0, unit = unit,
                        presets = listOf(0.0, 2.0, 5.0, 10.0, 20.0)
                    )
                    Spacer(Modifier.height(10.dp))
                    PhotoField(photoPath, { photoPath = it })
                    Spacer(Modifier.height(8.dp))
                    PresetChip(if (showMore) "Hide extra details" else "＋ Batch, expiry, supplier, notes", onClick = { showMore = !showMore })
                    if (showMore) {
                        Spacer(Modifier.height(10.dp))
                        FieldLabel("Batch number (optional)")
                        FarmaTextField(batchNo, { batchNo = it }, "Batch number", leading = "#")
                        Spacer(Modifier.height(10.dp))
                        DatePickerField("Expiry date (optional)", expiryDate, { expiryDate = it }, allowClear = true)
                        if (category == Categories.MEDICINE || category == Categories.CHEMICAL) {
                            Spacer(Modifier.height(10.dp))
                            FieldLabel("Withdrawal days (optional)")
                            QtyInput(
                                value = withdrawalDays, onChange = { withdrawalDays = it }, step = 1.0, min = 0.0, integer = true,
                                unit = "days", presets = listOf(0.0, 7.0, 14.0, 21.0, 28.0)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        FieldLabel("Supplier (optional)")
                        FarmaTextField(supplier, { supplier = it }, "Supplier", leading = "🚚")
                        Spacer(Modifier.height(10.dp))
                        FieldLabel("Notes (optional)")
                        FarmaTextField(notes, { notes = it }, "Notes", singleLine = false, minLines = 2)
                    }
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Save changes", onClick = {
                        when {
                            name.isBlank() -> error = "Item name cannot be empty."
                            else -> {
                                val updated = item.copy(
                                    name = name.trim(), category = category, unit = unit, reorderLevel = reorderLevel,
                                    batchNo = batchNo.trim(), expiryDate = expiryDate,
                                    withdrawalDays = if (category == Categories.MEDICINE || category == Categories.CHEMICAL) withdrawalDays.toInt().coerceAtLeast(0) else 0,
                                    supplier = supplier.trim(), notes = notes.trim(), photoPath = photoPath
                                )
                                val result = store.saveItem(updated)
                                if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save changes."
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("Changing unit changes how the balance is labelled; past ledger entries keep the unit they were recorded with.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = FarmaColors.Line)
        Spacer(Modifier.height(12.dp))
        Text("STOCK LEDGER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Faint, letterSpacing = 0.6.sp)
        Spacer(Modifier.height(5.dp))
        if (moves.isEmpty()) {
            Text("No stock movements recorded yet.", fontSize = 13.sp, color = FarmaColors.Quiet)
        } else {
            moves.forEach { move ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text("${move.reason} · ${Dates.display(move.date)}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                        if (move.note.isNotBlank()) Text(move.note, fontSize = 11.sp, color = FarmaColors.Quiet, lineHeight = 15.sp)
                    }
                    Text(
                        "${if (move.delta > 0) "+" else ""}${Numbers.qty(move.delta)} ${move.unit}",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if (move.delta > 0) FarmaColors.GreenDark else FarmaColors.Ink
                    )
                }
            }
            Text("Showing the ${moves.size} most recent movement${if (moves.size == 1) "" else "s"}.", fontSize = 11.sp, color = FarmaColors.Faint, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text("Records stay on this phone even with no network. Reorder reminders and low-stock warnings use the level above.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
    }
}
