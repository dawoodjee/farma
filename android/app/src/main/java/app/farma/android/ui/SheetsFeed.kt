package app.farma.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Categories
import app.farma.android.data.Feeding
import app.farma.android.data.Ids
import app.farma.android.data.Ration
import app.farma.android.data.RationPart
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers

private data class DraftPart(val itemId: String, val parts: Double)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedNowSheet(store: FarmaStore, modal: FarmaModal.FeedNow, onDismiss: () -> Unit) {
    val activeAnimals = store.livestock.filter { !it.archived && it.count > 0 }
    val feedItems = store.items.filter { !it.archived && it.category == Categories.FEED }
    val lastOverall = store.feedings.maxByOrNull { it.createdAt }
    val initialGroup = lastOverall?.livestockId?.takeIf { id -> activeAnimals.any { it.id == id } } ?: activeAnimals.firstOrNull()?.id ?: ""
    val initialFeed = lastOverall?.feedItemId?.takeIf { id -> feedItems.any { it.id == id } } ?: feedItems.firstOrNull()?.id ?: ""
    fun suggestionFor(groupId: String, feedId: String): Feeding? =
        store.feedings.filter { it.livestockId == groupId && it.feedItemId == feedId }.maxByOrNull { it.date + "_" + it.createdAt }
            ?: store.feedings.filter { it.livestockId == groupId }.maxByOrNull { it.date + "_" + it.createdAt }

    var groupId by remember { mutableStateOf(initialGroup) }
    var feedId by remember { mutableStateOf(initialFeed) }
    val initialSuggestion = suggestionFor(initialGroup, initialFeed)
    var qty by remember { mutableStateOf(initialSuggestion?.qty ?: if (feedItems.firstOrNull()?.unit.equals("Bag", true)) 0.5 else 1.0) }
    var meal by remember { mutableStateOf("Morning") }
    var date by remember { mutableStateOf(modal.date.ifBlank { Dates.today() }) }
    var note by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var showGroupPicker by remember { mutableStateOf(false) }
    var showFeedPicker by remember { mutableStateOf(false) }

    val group = activeAnimals.firstOrNull { it.id == groupId }
    val feed = feedItems.firstOrNull { it.id == feedId }
    val lastSame = if (group != null && feed != null) suggestionFor(group.id, feed.id) else null
    val balance = feed?.let { store.balances[it.id] ?: 0.0 } ?: 0.0

    fun chooseGroup(id: String) {
        groupId = id
        val suggestion = suggestionFor(id, feedId)
        if (suggestion != null) qty = suggestion.qty else if (qty <= 0.0) qty = 0.5
        error = ""
        showGroupPicker = false
    }
    fun chooseFeed(id: String) {
        feedId = id
        val suggestion = suggestionFor(groupId, id)
        if (suggestion != null) qty = suggestion.qty
        error = ""
        showFeedPicker = false
    }

    FarmaSheet(
        title = "Feed now", onDismiss = onDismiss,
        subtitle = "Check who and what, adjust the amount with + and −, then record."
    ) {
        if (activeAnimals.isEmpty() || feedItems.isEmpty()) {
            InfoBanner(
                when {
                    activeAnimals.isEmpty() && feedItems.isEmpty() -> "Add animals in Herd and feed items in Stock first. Then come back to record feeding."
                    activeAnimals.isEmpty() -> "Add animals in Herd first. Feeding is recorded against a group or animal."
                    else -> "Add feed items in Stock first — for example Maize, No. 3, Weaner, Grower or W. Pellet."
                },
                tone = BannerTone.INFO
            )
            SheetActions("Close", onDismiss, onCancel = null)
            return@FarmaSheet
        }

        FieldLabel("1 · Who and what")
        FarmaCard(containerColor = FarmaColors.Card, border = null, padding = 13.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EmojiBadge(group?.emoji ?: "🐖", size = 40.dp, background = FarmaColors.GreenSoft)
                Column(Modifier.weight(1f)) {
                    Text(group?.displayName ?: "Choose a group", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                    Text(if (group?.isIndividual == true) "One animal" else "${group?.count ?: 0} animals", fontSize = 12.sp, color = FarmaColors.Quiet)
                }
                PresetChip(if (showGroupPicker) "Close" else "Change", onClick = { showGroupPicker = !showGroupPicker; showFeedPicker = false })
            }
            if (showGroupPicker) {
                Spacer(Modifier.height(9.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeAnimals.forEach { animal ->
                        PresetChip(
                            "${animal.emoji} ${animal.displayName} · ${animal.count}",
                            selected = groupId == animal.id, onClick = { chooseGroup(animal.id) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EmojiBadge("🌾", size = 40.dp, background = FarmaColors.GreenSoft)
                Column(Modifier.weight(1f)) {
                    Text(feed?.name ?: "Choose a feed", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                    Text(feed?.let { "${Numbers.qty(balance)} ${it.unit} on hand" } ?: "No feed selected", fontSize = 12.sp, color = if (feed != null && balance <= 0.0) FarmaColors.Amber else FarmaColors.Quiet)
                }
                PresetChip(if (showFeedPicker) "Close" else "Change", onClick = { showFeedPicker = !showFeedPicker; showGroupPicker = false })
            }
            if (showFeedPicker) {
                Spacer(Modifier.height(9.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    feedItems.forEach { item ->
                        val bal = store.balances[item.id] ?: 0.0
                        val low = isLowStock(bal, item.reorderLevel)
                        PresetChip(
                            "${item.name} · ${Numbers.qty(bal)} ${item.unit}" + if (low) " ⚠" else "",
                            selected = feedId == item.id, onClick = { chooseFeed(item.id) }
                        )
                    }
                }
            }
        }
        if (feed != null && balance <= 0.0) {
            Spacer(Modifier.height(8.dp))
            InfoBanner("${feed.name} is at ${Numbers.qty(balance)} ${feed.unit} on hand. You can still record the feeding; stock will go below zero so the report shows it.", tone = BannerTone.WARN)
        }
        Spacer(Modifier.height(14.dp))

        if (feed != null) {
            FieldLabel("2 · How much ${feed.name}?")
            QtyInput(
                value = qty, onChange = { qty = it; error = "" }, step = if (feed.unit.equals("Bag", true)) 0.5 else 1.0,
                min = 0.0, unit = feed.unit,
                presets = if (feed.unit.equals("Bag", true)) listOf(0.5, 1.0, 2.0, 4.0, 5.0) else listOf(1.0, 2.0, 5.0, 10.0, 20.0)
            )
            if (lastSame != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetChip("↺ Last time: ${Numbers.qty(lastSame.qty)} ${lastSame.unit}", selected = kotlin.math.abs(qty - lastSame.qty) < 0.001, onClick = { qty = lastSame.qty; error = "" })
                    if (lastSame.date.isNotBlank()) Text("on ${Dates.short(lastSame.date)}", fontSize = 11.sp, color = FarmaColors.Faint)
                }
            }
            if (qty > 0.0) {
                Spacer(Modifier.height(8.dp))
                val after = balance - qty
                Text(
                    "After this feeding: ${feed.name} ${Numbers.qty(after)} ${feed.unit}" + if (after < 0.0) " · below zero" else "",
                    fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (after < 0.0) FarmaColors.Amber else FarmaColors.Quiet
                )
            }
            Spacer(Modifier.height(14.dp))
            FieldLabel("3 · When?")
            ChoiceChips(listOf("Morning", "Midday", "Evening", "Other"), meal, { meal = it })
            Spacer(Modifier.height(10.dp))
            DatePickerField("Date", date, { date = it })
            Spacer(Modifier.height(10.dp))
            FarmaTextField(note, { note = it }, "Note (optional)", singleLine = false, minLines = 2)
            Spacer(Modifier.height(10.dp))
            PhotoField(photoPath, { photoPath = it })
        }
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        val g = group
        val f = feed
        SheetActions(
            primaryText = "Record feed",
            enabled = g != null && f != null && qty > 0.0,
            onPrimary = {
                when {
                    g == null -> error = "Choose who you are feeding."
                    f == null -> error = "Choose the feed."
                    qty <= 0.0 -> error = "Use + to set how much feed was used."
                    date.isBlank() -> error = "Choose a date."
                    else -> {
                        val result = store.recordFeeding(g, f, qty, date, meal, note, photoPath)
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this feeding."
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Stock is deducted automatically. A feeding is only saved when you tap Record feed.", fontSize = 11.sp, color = FarmaColors.Faint)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MixSheet(store: FarmaStore, modal: FarmaModal.Mix, onDismiss: () -> Unit) {
    val rations = store.rations.filter { it.components.isNotEmpty() }
    val initial = modal.rationId.takeIf { it.isNotBlank() }?.let { id -> rations.firstOrNull { it.id == id } } ?: rations.firstOrNull()
    var rationId by remember { mutableStateOf(initial?.id ?: "") }
    val ration = rations.firstOrNull { it.id == rationId }
    var outputQty by remember { mutableStateOf(1.0) }
    var date by remember { mutableStateOf(Dates.today()) }
    var note by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    FarmaSheet(
        title = "Mix a batch", onDismiss = onDismiss,
        subtitle = "Farma works out each ingredient from the parts and moves them into the output feed."
    ) {
        if (rations.isEmpty()) {
            InfoBanner("Create a ration on the Feed tab first, then come back to mix a batch.", tone = BannerTone.INFO)
            SheetActions("Close", onDismiss, onCancel = null)
            return@FarmaSheet
        }
        if (rations.size > 1) {
            FieldLabel("Which ration?")
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rations.forEach { r -> PresetChip(r.name, selected = rationId == r.id, onClick = { rationId = r.id; error = "" }) }
            }
            Spacer(Modifier.height(14.dp))
        }
        if (ration != null) {
            val totalParts = ration.components.sumOf { it.parts }
            val outputItem = store.items.firstOrNull { it.id == ration.outputItemId }
            val outputUnit = outputItem?.unit ?: "Bag"
            val outputBalance = store.balances[ration.outputItemId] ?: 0.0
            val preview = ration.components.map { part ->
                val item = store.items.firstOrNull { it.id == part.itemId }
                val need = if (totalParts > 0) Numbers.round2(outputQty * part.parts / totalParts) else 0.0
                Triple(part, item, need)
            }
            val missing = preview.any { it.second == null }

            FieldLabel("How many $outputUnit of ${ration.outputItemName} are you making?")
            QtyInput(
                value = outputQty, onChange = { outputQty = it; error = "" }, step = 0.5, min = 0.5,
                unit = outputUnit, presets = listOf(1.0, 2.0, 5.0, 10.0, 20.0)
            )
            Spacer(Modifier.height(12.dp))
            FarmaCard(containerColor = FarmaColors.Card, border = null, padding = 13.dp) {
                Text("This batch uses", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                Spacer(Modifier.height(6.dp))
                preview.forEachIndexed { idx, (part, item, need) ->
                    val unit = item?.unit ?: "?"
                    val before = item?.let { store.balances[it.id] ?: 0.0 } ?: 0.0
                    val after = before - need
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(part.itemName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                            Text("${Numbers.qty(part.parts)} of ${Numbers.qty(totalParts)} parts", fontSize = 11.sp, color = FarmaColors.Quiet)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("− ${Numbers.qty(need)} $unit", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (after < 0.0) FarmaColors.Amber else FarmaColors.Ink)
                            Text("${Numbers.qty(before)} → ${Numbers.qty(after)}", fontSize = 11.sp, color = if (after < 0.0) FarmaColors.Amber else FarmaColors.Quiet)
                        }
                    }
                    if (idx < preview.lastIndex) HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(vertical = 4.dp))
                }
                HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(vertical = 6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Adds to ${ration.outputItemName}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink, modifier = Modifier.weight(1f))
                    Text("+ ${Numbers.qty(outputQty)} $outputUnit  ·  ${Numbers.qty(outputBalance)} → ${Numbers.qty(outputBalance + outputQty)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FarmaColors.GreenDeep)
                }
                if (preview.any { (_, item, need) -> item != null && (store.balances[item.id] ?: 0.0) - need < 0.0 }) {
                    Spacer(Modifier.height(6.dp))
                    Text("One or more ingredients will go below zero. You can still record the mix; stock will show the shortfall.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Amber)
                }
                if (missing) {
                    Spacer(Modifier.height(6.dp))
                    Text("An ingredient in this ration is missing from stock. Add it or edit the ration first.", fontSize = 11.sp, color = FarmaColors.Red)
                }
            }
            Spacer(Modifier.height(12.dp))
            DatePickerField("Date", date, { date = it })
            Spacer(Modifier.height(10.dp))
            FarmaTextField(note, { note = it }, "Note (optional) — e.g. batch for Growers", singleLine = false, minLines = 2)
            Spacer(Modifier.height(10.dp))
            PhotoField(photoPath, { photoPath = it })
            if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
            SheetActions(
                primaryText = "Record mix", enabled = outputQty > 0.0 && !missing,
                onPrimary = {
                    if (ration == null) error = "Choose a ration."
                    else if (outputQty <= 0.0) error = "Set how much you are making."
                    else {
                        val result = store.recordMix(ration, outputQty, date, note, photoPath)
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not record this mix."
                    }
                },
                onCancel = onDismiss
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RationEditorSheet(store: FarmaStore, modal: FarmaModal.EditRation, onDismiss: () -> Unit) {
    val existing = modal.rationId.takeIf { it.isNotBlank() }?.let { id -> store.rations.firstOrNull { it.id == id } }
    val feedChoices = store.items.filter { !it.archived && it.category == Categories.FEED }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var outputItemId by remember { mutableStateOf(existing?.outputItemId ?: feedChoices.firstOrNull()?.id ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var parts by remember {
        mutableStateOf(
            existing?.components?.map { DraftPart(it.itemId, it.parts) }
                ?: listOfNotNull(feedChoices.firstOrNull()?.let { DraftPart(it.id, 10.0) })
        )
    }
    var error by remember { mutableStateOf("") }
    val unusedChoice = feedChoices.firstOrNull { item -> parts.none { it.itemId == item.id } }

    FarmaSheet(
        title = if (existing == null) "New ration" else "Edit ration", onDismiss = onDismiss,
        subtitle = "Save a mixing ratio once, then record each batch from the Feed tab."
    ) {
        if (feedChoices.isEmpty()) {
            InfoBanner("Add feed items in Stock first — for example Maize, No. 3, Weaner, Grower or W. Pellet. Then create a ration.", tone = BannerTone.INFO)
            SheetActions("Close", onDismiss, onCancel = null)
            return@FarmaSheet
        }
        FieldLabel("Ration name")
        FarmaTextField(name, { name = it; error = "" }, "e.g. Grower mix", leading = "🥣")
        Spacer(Modifier.height(12.dp))
        FieldLabel("This ration makes")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            feedChoices.forEach { item ->
                PresetChip(item.name, selected = outputItemId == item.id, onClick = { outputItemId = item.id; error = "" })
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Ingredients & parts", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
            Text("Total ${Numbers.qty(parts.sumOf { it.parts })} parts", fontSize = 12.sp, color = FarmaColors.Quiet)
        }
        Spacer(Modifier.height(3.dp))
        Text("Parts are relative. For example: 60 maize, 30 concentrate, 10 pellet. You do not need percentages.", fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
        Spacer(Modifier.height(8.dp))

        parts.forEachIndexed { idx, draft ->
            val currentPart = draft
            FarmaCard(padding = 12.dp, shape = RoundedCornerShape(18.dp), containerColor = FarmaColors.Card, border = null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Ingredient ${idx + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Quiet)
                    if (parts.size > 1) {
                        PresetChip("Remove", onClick = { parts = parts.filterIndexed { i, _ -> i != idx }; error = "" })
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    feedChoices.forEach { item ->
                        PresetChip(item.name, selected = currentPart.itemId == item.id, onClick = {
                            parts = parts.mapIndexed { i, p -> if (i == idx) p.copy(itemId = item.id) else p }
                            error = ""
                        })
                    }
                }
                Spacer(Modifier.height(10.dp))
                FieldLabel("Parts of ${feedChoices.firstOrNull { it.id == currentPart.itemId }?.name ?: "ingredient"}")
                QtyInput(
                    value = currentPart.parts, onChange = { v ->
                        parts = parts.mapIndexed { i, p -> if (i == idx) p.copy(parts = v) else p }
                        error = ""
                    }, step = 5.0, min = 0.0, unit = "parts", presets = listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0)
                )
            }
            Spacer(Modifier.height(9.dp))
        }
        if (unusedChoice != null) {
            SoftButton("＋ Add another ingredient", onClick = {
                parts = parts + DraftPart(unusedChoice.id, 10.0)
                error = ""
            }, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
        FarmaTextField(notes, { notes = it }, "Notes (optional) — e.g. for growers after 10 weeks", singleLine = false, minLines = 2)
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = if (existing == null) "Save ration" else "Save changes",
            onPrimary = {
                val cleanParts = parts.filter { it.parts > 0.0 }
                when {
                    name.isBlank() -> error = "Give this ration a name, for example Grower mix."
                    outputItemId.isBlank() -> error = "Choose the feed this ration makes."
                    cleanParts.isEmpty() -> error = "Add at least one ingredient with parts above zero."
                    else -> {
                        val pairs = cleanParts.mapNotNull { p -> store.items.firstOrNull { it.id == p.itemId }?.let { it to p.parts } }
                        if (pairs.size != cleanParts.size) {
                            error = "Choose an ingredient for every row, or remove the empty row."
                        } else {
                            val result = store.saveRation(existing?.id ?: "", name, outputItemId, pairs, notes)
                            if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this ration."
                        }
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Editing a ration does not change batches you already recorded.", fontSize = 11.sp, color = FarmaColors.Faint)
    }
}
