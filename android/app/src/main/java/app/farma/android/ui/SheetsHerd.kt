package app.farma.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.farma.android.data.EventTypes
import app.farma.android.data.Ids
import app.farma.android.data.Livestock
import app.farma.android.data.Species
import app.farma.android.domain.Dates

private val eventOptions = listOf(
    Triple(EventTypes.BIRTH, "Births", "🐣"),
    Triple(EventTypes.MORTALITY, "Deaths", "🕊️"),
    Triple(EventTypes.SOLD, "Sold", "💰"),
    Triple(EventTypes.CULLED, "Culled", "✂️"),
    Triple(EventTypes.PURCHASE, "Added", "➕")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CountEventSheet(store: FarmaStore, modal: FarmaModal.CountEvent, onDismiss: () -> Unit) {
    val farm = store.farm ?: return
    var type by remember { mutableStateOf(modal.type.ifBlank { EventTypes.BIRTH }) }
    var date by remember { mutableStateOf(Dates.today()) }
    var count by remember { mutableStateOf(1.0) }
    var note by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    val eligible = remember(type, store.livestock) {
        val active = store.livestock.filter { !it.archived }
        when (type) {
            EventTypes.BIRTH, EventTypes.PURCHASE -> active.filter { !it.isIndividual }
            else -> active.filter { it.count > 0 }
        }
    }
    var selectedId by remember { mutableStateOf(modal.livestockId) }
    LaunchedEffect(eligible, type) {
        if (eligible.none { it.id == selectedId }) selectedId = eligible.firstOrNull()?.id ?: ""
    }
    val selected = eligible.firstOrNull { it.id == selectedId }
    val label = eventOptions.firstOrNull { it.first == type }?.second ?: "Event"

    FarmaSheet(
        title = "Record a count change", onDismiss = onDismiss,
        subtitle = "The group count and the daily report update together."
    ) {
        FieldLabel("What happened?")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            eventOptions.forEach { (key, name, emoji) ->
                PresetChip("$emoji $name", selected = type == key, onClick = { type = key; count = 1.0; error = "" })
            }
        }
        Spacer(Modifier.height(14.dp))
        FieldLabel("Which group or animal?")
        if (eligible.isEmpty()) {
            InfoBanner(
                if (type == EventTypes.BIRTH || type == EventTypes.PURCHASE) "Add a group first. Births and added animals go into a group, or add a new group from the Herd tab."
                else "There are no animals with a count above zero. Add animals from the Herd tab first.",
                tone = BannerTone.INFO
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                eligible.forEach { animal ->
                    PresetChip(
                        "${animal.emoji} ${animal.displayName}" + if (animal.isIndividual) "" else " · ${animal.count}",
                        selected = selectedId == animal.id, onClick = { selectedId = animal.id; error = "" }
                    )
                }
            }
            if (type == EventTypes.BIRTH) {
                Spacer(Modifier.height(6.dp))
                Text("Tip: use a separate piglet group for newborns, then move them to a weaner group later.", fontSize = 12.sp, color = FarmaColors.Faint)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (selected != null) {
            if (selected.isIndividual) {
                InfoBanner("One animal is selected, so the count changes by 1.", tone = BannerTone.INFO)
                Spacer(Modifier.height(10.dp))
            } else {
                FieldLabel("How many?")
                QtyInput(
                    value = count, onChange = { count = it; error = "" }, step = 1.0, min = 1.0,
                    max = if (type in listOf(EventTypes.MORTALITY, EventTypes.SOLD, EventTypes.CULLED)) selected.count.toDouble() else null,
                    presets = listOf(1.0, 2.0, 5.0, 10.0, 20.0), integer = true, unit = "animals"
                )
                Spacer(Modifier.height(12.dp))
            }
            DatePickerField("Date", date, { date = it })
            Spacer(Modifier.height(10.dp))
            FarmaTextField(note, { note = it }, "Note (optional) — e.g. farrowing pen 2", singleLine = false, minLines = 2)
            Spacer(Modifier.height(10.dp))
            PhotoField(photoPath, { photoPath = it })
        }
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        if (eligible.isEmpty()) {
            SheetActions(primaryText = "Close", onPrimary = onDismiss, onCancel = null)
        } else {
            SheetActions(
                primaryText = "Record $label",
                onPrimary = {
                val target = selected
                if (target == null) { error = "Choose a group or animal." }
                else {
                    val n = if (target.isIndividual) 1 else count.toInt()
                    when {
                        n < 1 -> error = "Enter at least 1."
                        type in listOf(EventTypes.MORTALITY, EventTypes.SOLD, EventTypes.CULLED) && n > target.count ->
                            error = "There are only ${target.count} in ${target.displayName}. Enter $target.count or fewer."
                        date.isBlank() -> error = "Choose a date."
                        else -> {
                            val result = store.recordEvent(target.id, type, n, date, note, photoPath)
                            if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this change."
                        }
                    }
                }
                },
                onCancel = onDismiss
            )
        }
        Spacer(Modifier.height(4.dp))
        Text("${farm.name} · saved on this phone even with no network", fontSize = 11.sp, color = FarmaColors.Faint)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddLivestockSheet(store: FarmaStore, modal: FarmaModal.AddLivestock, onDismiss: () -> Unit) {
    val farm = store.farm ?: return
    val existing = modal.livestockId?.let { id -> store.livestock.firstOrNull { it.id == id } }
    var species by remember { mutableStateOf(existing?.species ?: modal.species) }
    var name by remember { mutableStateOf(existing?.name ?: defaultGroupName(species)) }
    var category by remember { mutableStateOf(existing?.category?.ifBlank { "Mixed herd" } ?: "Mixed herd") }
    var tag by remember { mutableStateOf(existing?.tag ?: "") }
    var isIndividual by remember { mutableStateOf(existing?.isIndividual ?: false) }
    var count by remember { mutableStateOf(if (existing != null) existing.count.toDouble().coerceAtLeast(1.0) else 1.0) }
    var photoPath by remember { mutableStateOf(existing?.photoPath ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var error by remember { mutableStateOf("") }

    val speciesOptions = if (species in Species.ALL) Species.ALL else Species.ALL + species
    val categories = if (species == "Pig") Species.pigCategories() else Species.categories(species)

    FarmaSheet(
        title = if (existing == null) "Add animals" else "Edit group",
        onDismiss = onDismiss,
        subtitle = if (existing == null) "A group is a pen, batch or herd. One animal has a tag." else "Counts are changed with events, so the report always adds up."
    ) {
        if (existing == null) {
            FieldLabel("What kind of animals?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                speciesOptions.forEach { sp ->
                    PresetChip("${Species.emoji(sp)} $sp", selected = species == sp, onClick = {
                        species = sp
                        name = defaultGroupName(sp)
                        category = "Mixed herd"
                        error = ""
                    })
                }
            }
            Spacer(Modifier.height(12.dp))
            FieldLabel("One animal or a group?")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PresetChip("👥 Group / pen", selected = !isIndividual, onClick = { isIndividual = false; error = "" })
                PresetChip("👤 One animal", selected = isIndividual, onClick = { isIndividual = true; count = 1.0; error = "" })
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EmojiBadge(existing.emoji, size = 46.dp)
                Column(Modifier.weight(1f)) {
                    Text("${existing.displayName} · ${existing.count} ${if (existing.isIndividual) "animal" else "animals"}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                    Text("Record births, deaths, sales or culling on the Herd tab to change the count.", fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        FieldLabel(if (isIndividual) "Name (optional)" else "Group or pen name")
        FarmaTextField(name, { name = it; error = "" }, if (isIndividual) "e.g. Mama pig" else "e.g. Sows, Pen B", leading = if (isIndividual) "👤" else "🏷️")
        Spacer(Modifier.height(12.dp))

        if (isIndividual) {
            FieldLabel("Tag or ear number")
            FarmaTextField(tag, { tag = it; error = "" }, "e.g. 024", leading = "#")
        } else {
            FieldLabel("What is in this group?")
            ChoiceChips(categories, category, { category = it })
            Spacer(Modifier.height(12.dp))
            if (existing == null) {
                FieldLabel("How many animals?")
                QtyInput(
                    value = count, onChange = { count = it; error = "" }, step = 1.0, min = 1.0, unit = "animals",
                    presets = if (species == "Pig") listOf(1.0, 5.0, 10.0, 20.0, 50.0, 100.0) else listOf(1.0, 5.0, 10.0, 20.0, 50.0),
                    integer = true
                )
                Spacer(Modifier.height(12.dp))
            }
            FieldLabel("Tag or pen code (optional)")
            FarmaTextField(tag, { tag = it; error = "" }, "e.g. Pen B", leading = "#")
        }
        Spacer(Modifier.height(12.dp))
        PhotoField(photoPath, { photoPath = it })
        Spacer(Modifier.height(10.dp))
        FarmaTextField(notes, { notes = it }, "Anything to remember (optional)", singleLine = false, minLines = 2)
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = if (existing == null) "Add to herd" else "Save changes",
            onPrimary = {
                val cleanName = name.trim().ifBlank { if (isIndividual) species else defaultGroupName(species) }
                if (isIndividual && name.trim().isBlank() && tag.trim().isBlank()) {
                    error = "Give this animal a tag or a name so you can tell it apart."
                } else if (existing == null && !isIndividual && count < 1.0) {
                    error = "Add at least one animal. Use + to increase the count."
                } else {
                    val now = System.currentTimeMillis()
                    val model = Livestock(
                        id = existing?.id ?: Ids.newId(), farmId = farm.id, species = species, name = cleanName,
                        category = if (isIndividual) existing?.category ?: "Individual" else category, tag = tag.trim(),
                        isIndividual = isIndividual, count = if (isIndividual) 1 else if (existing == null) count.toInt() else existing.count,
                        photoPath = photoPath, notes = notes.trim(), archived = existing?.archived ?: false,
                        createdAt = existing?.createdAt ?: now, updatedAt = existing?.updatedAt ?: now
                    )
                    val result = store.saveLivestock(model)
                    if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this animal."
                }
            },
            onCancel = onDismiss
        )
    }
}

private fun defaultGroupName(species: String): String = when (species) {
    "Pig" -> "Pigs"
    "Goat" -> "Goats"
    "Sheep" -> "Sheep"
    "Duck" -> "Ducks"
    "Ducks" -> "Ducks"
    "Goose" -> "Geese"
    "Guineafowl" -> "Guineafowl"
    else -> species
}
