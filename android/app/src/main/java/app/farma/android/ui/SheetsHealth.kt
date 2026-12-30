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
import androidx.compose.foundation.rememberScrollState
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
import app.farma.android.data.Ids
import app.farma.android.data.Item
import app.farma.android.data.Sample
import app.farma.android.data.Treatment
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers

private val quickDiagnoses = listOf("Cough", "Diarrhoea", "Worm burden", "Wound", "Skin / parasites", "Fever", "Not eating")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TreatmentSheet(store: FarmaStore, modal: FarmaModal.Treatment, onDismiss: () -> Unit, onAddMedicine: () -> Unit) {
    val farm = store.farm ?: return
    val parent = modal.followUpOf.takeIf { it.isNotBlank() }?.let { id -> store.treatments.firstOrNull { it.id == id } }
    val animals = store.livestock.filter { !it.archived }
    val medicines = store.items.filter { !it.archived && (it.category == Categories.MEDICINE || it.category == Categories.CHEMICAL) }

    var scopeId by remember { mutableStateOf(parent?.livestockId ?: "") }
    var scopeLabel by remember { mutableStateOf(parent?.scopeLabel ?: "Whole farm") }
    var diagnosis by remember { mutableStateOf(parent?.diagnosis ?: "") }
    var medicineId by remember { mutableStateOf("") }
    var qtyUsed by remember { mutableStateOf(1.0) }
    var doseNote by remember { mutableStateOf(parent?.doseNote ?: "") }
    var date by remember { mutableStateOf(Dates.today()) }
    var followUpDate by remember { mutableStateOf("") }
    var withdrawalDays by remember { mutableStateOf((store.farm?.defaultWithdrawalDays ?: 0).toDouble()) }
    var notes by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    val selectedMedicine = medicines.firstOrNull { it.id == medicineId }
    fun chooseMedicine(item: Item) {
        medicineId = item.id
        qtyUsed = when {
            item.unit.equals("ml", true) -> 5.0
            item.unit.equals("kg", true) -> 0.5
            else -> 1.0
        }
        withdrawalDays = (if (item.withdrawalDays > 0) item.withdrawalDays else (store.farm?.defaultWithdrawalDays ?: 0)).toDouble()
        error = ""
    }
    val unitPresets = when {
        selectedMedicine?.unit.equals("ml", true) -> listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0)
        selectedMedicine?.unit.equals("kg", true) -> listOf(0.5, 1.0, 2.0, 5.0, 10.0)
        else -> listOf(1.0, 2.0, 5.0, 10.0, 20.0)
    }
    val qtyStep = if (selectedMedicine?.unit.equals("kg", true)) 0.5 else if (selectedMedicine?.unit.equals("ml", true)) 1.0 else 1.0
    val withdrawalEnd = if (withdrawalDays > 0.0 && date.isNotBlank()) Dates.addDays(date, withdrawalDays.toInt().toLong()) else ""

    FarmaSheet(
        title = if (parent == null) "Treat an animal" else "Follow-up treatment", onDismiss = onDismiss,
        subtitle = if (parent == null) "Medicine comes out of stock; Farma reminds you about the follow-up and withdrawal."
        else "Saving this marks the earlier follow-up as done."
    ) {
        if (parent != null) {
            InfoBanner("Follow-up for ${parent.scopeLabel} · ${parent.diagnosis}. Adjust anything that changed, then save.", tone = BannerTone.INFO)
            Spacer(Modifier.height(10.dp))
        }
        if (medicines.isEmpty()) {
            InfoBanner("Add a medicine or chemical to stock before recording a treatment. Farma uses its unit and withdrawal days, and deducts what you use.", tone = BannerTone.INFO)
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Add a medicine item", onClick = { onDismiss(); onAddMedicine() }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            SoftButton("Cancel", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            return@FarmaSheet
        }

        FieldLabel("1 · Who is being treated?")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("🏡 Whole farm", selected = scopeId.isBlank(), onClick = { scopeId = ""; scopeLabel = "Whole farm"; error = "" })
            animals.forEach { animal ->
                PresetChip("${animal.emoji} ${animal.displayName}", selected = scopeId == animal.id, onClick = { scopeId = animal.id; scopeLabel = animal.displayName; error = "" })
            }
        }
        if (scopeId.isNotBlank() && animals.none { it.id == scopeId }) {
            Spacer(Modifier.height(5.dp))
            Text("Scope kept from the earlier record: $scopeLabel", fontSize = 11.sp, color = FarmaColors.Faint)
        }
        Spacer(Modifier.height(14.dp))

        FieldLabel("2 · What is the problem?")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            quickDiagnoses.forEach { d ->
                PresetChip(d, selected = diagnosis == d, onClick = { diagnosis = d; error = "" })
            }
            PresetChip("Other", selected = diagnosis.isNotBlank() && diagnosis !in quickDiagnoses, onClick = { diagnosis = ""; error = "" })
        }
        Spacer(Modifier.height(8.dp))
        FarmaTextField(diagnosis, { diagnosis = it; error = "" }, "Or describe the problem in a few words", leading = "🩺")
        Spacer(Modifier.height(14.dp))

        FieldLabel("3 · Which medicine?")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            medicines.forEach { item ->
                val bal = store.balances[item.id] ?: 0.0
                PresetChip("${item.name} · ${Numbers.qty(bal)} ${item.unit}" + if (isLowStock(bal, item.reorderLevel)) " ⚠" else "", selected = medicineId == item.id, onClick = { chooseMedicine(item) })
            }
        }
        if (selectedMedicine != null) {
            val bal = store.balances[selectedMedicine.id] ?: 0.0
            if (bal <= 0.0) {
                Spacer(Modifier.height(6.dp))
                InfoBanner("${selectedMedicine.name} is at ${Numbers.qty(bal)} ${selectedMedicine.unit}. You can still record the treatment; stock will go below zero.", tone = BannerTone.WARN)
            }
            Spacer(Modifier.height(12.dp))
            FieldLabel("How much ${selectedMedicine.name} was used?")
            QtyInput(
                value = qtyUsed, onChange = { qtyUsed = it; error = "" }, step = qtyStep, min = 0.0,
                unit = selectedMedicine.unit, presets = unitPresets
            )
            Spacer(Modifier.height(10.dp))
            FieldLabel("Dose per animal (optional)")
            FarmaTextField(doseNote, { doseNote = it }, "e.g. 2 ml per pig", leading = "💉")
        }
        Spacer(Modifier.height(14.dp))

        FieldLabel("4 · When?")
        DatePickerField("Treatment date", date, { date = it; error = "" })
        Spacer(Modifier.height(10.dp))
        FieldLabel("Next follow-up (optional)")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("None", selected = followUpDate.isBlank(), onClick = { followUpDate = "" })
            listOf(1 to "Tomorrow", 3 to "In 3 days", 7 to "In 1 week", 14 to "In 2 weeks").forEach { (days, label) ->
                val target = Dates.addDays(Dates.today(), days.toLong())
                PresetChip(label, selected = followUpDate == target, onClick = { followUpDate = target; error = "" })
            }
        }
        Spacer(Modifier.height(8.dp))
        DatePickerField("Follow-up date", followUpDate, { followUpDate = it; error = "" }, allowClear = true, placeholder = "No follow-up")
        Spacer(Modifier.height(10.dp))
        FieldLabel("Withdrawal period (days after treatment)")
        QtyInput(
            value = withdrawalDays, onChange = { withdrawalDays = it }, step = 1.0, min = 0.0, integer = true,
            unit = "days", presets = listOf(0.0, 7.0, 14.0, 21.0, 28.0)
        )
        if (withdrawalEnd.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            InfoBanner("Meat withdrawal reminder: safe from ${Dates.display(withdrawalEnd)}. Farma will show this on Home and in the report until then. Always follow the product label and your vet.", tone = BannerTone.WARN)
        }
        Spacer(Modifier.height(10.dp))
        FarmaTextField(notes, { notes = it }, "Notes (optional)", singleLine = false, minLines = 2)
        Spacer(Modifier.height(10.dp))
        PhotoField(photoPath, { photoPath = it })
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = if (parent == null) "Save treatment" else "Save follow-up",
            enabled = selectedMedicine != null && diagnosis.isNotBlank(),
            onPrimary = {
                val med = selectedMedicine
                when {
                    diagnosis.isBlank() -> error = "Choose or describe the problem."
                    med == null -> error = "Choose the medicine you used."
                    qtyUsed <= 0.0 -> error = "Enter how much medicine was used."
                    date.isBlank() -> error = "Choose the treatment date."
                    followUpDate.isNotBlank() && followUpDate < date -> error = "Follow-up date cannot be before the treatment date."
                    else -> {
                        val now = System.currentTimeMillis()
                        val tx = Treatment(
                            id = Ids.newId(), farmId = farm.id, livestockId = scopeId, scopeLabel = scopeLabel,
                            diagnosis = diagnosis.trim(), medicineItemId = med.id, medicineName = med.name,
                            qtyUsed = qtyUsed, unit = med.unit, doseNote = doseNote.trim(), date = date,
                            followUpDate = followUpDate, followUpDone = false, followUpOf = parent?.id ?: "",
                            withdrawalDays = withdrawalDays.toInt().coerceAtLeast(0), notes = notes.trim(),
                            photoPath = photoPath, treatedBy = store.actorName(), createdAt = now, updatedAt = now
                        )
                        val result = store.saveTreatment(tx)
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this treatment."
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Medicine is deducted from stock when you save. This is a record-keeper, not a prescription — follow your vet and the product label.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SampleSheet(store: FarmaStore, onDismiss: () -> Unit) {
    val farm = store.farm ?: return
    val animals = store.livestock.filter { !it.archived }
    val lastWeighIn = store.samples.filter { it.type == "Weigh-in" }.maxByOrNull { it.date + "_" + it.createdAt }
    val initialAnimal = lastWeighIn?.livestockId?.takeIf { id -> animals.any { it.id == id } } ?: animals.firstOrNull()?.id ?: ""
    var scopeId by remember { mutableStateOf(initialAnimal) }
    var scopeLabel by remember { mutableStateOf(if (initialAnimal.isBlank()) "Whole farm" else animals.firstOrNull { it.id == initialAnimal }?.displayName ?: "Whole farm") }
    var type by remember { mutableStateOf("Weigh-in") }
    val initialLast = lastWeighIn?.takeIf { it.livestockId == initialAnimal }
    var avgWeight by remember { mutableStateOf(initialLast?.avgWeight ?: 0.0) }
    var sampleCount by remember { mutableStateOf((initialLast?.sampleCount ?: 0).toDouble()) }
    var description by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(Dates.today()) }
    var note by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    fun previousFor(id: String): Sample? = store.samples.filter {
        it.type == "Weigh-in" && it.livestockId == id && it.avgWeight != null
    }.maxByOrNull { it.date + "_" + it.createdAt }

    fun chooseScope(id: String, label: String) {
        scopeId = id
        scopeLabel = label
        val prev = previousFor(id)
        avgWeight = prev?.avgWeight ?: 0.0
        sampleCount = (prev?.sampleCount ?: 0).toDouble()
        error = ""
    }

    val prevForScope = previousFor(scopeId)

    FarmaSheet(
        title = "Record a weigh-in or sample", onDismiss = onDismiss,
        subtitle = "Weights help you see growth; photos and notes keep the evidence."
    ) {
        if (animals.isEmpty() && type == "Weigh-in") {
            InfoBanner("Add animals in Herd first so you can weigh a group or an animal. You can still record a feed or other sample.", tone = BannerTone.INFO)
            Spacer(Modifier.height(10.dp))
        }
        FieldLabel("What are you recording?")
        ChoiceChips(listOf("Weigh-in", "Feed sample", "Other"), type, { type = it; error = "" })
        Spacer(Modifier.height(14.dp))

        FieldLabel("Which group or animal?")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("🏡 Whole farm", selected = scopeId.isBlank(), onClick = { chooseScope("", "Whole farm") })
            animals.forEach { animal ->
                PresetChip("${animal.emoji} ${animal.displayName}", selected = scopeId == animal.id, onClick = { chooseScope(animal.id, animal.displayName) })
            }
        }
        Spacer(Modifier.height(12.dp))

        if (type == "Weigh-in") {
            if (prevForScope?.avgWeight != null) {
                PresetChip(
                    "↺ Last: ${Numbers.qty(prevForScope.avgWeight ?: 0.0)} kg avg (n=${prevForScope.sampleCount}) · ${Dates.short(prevForScope.date)}",
                    onClick = {
                        avgWeight = prevForScope.avgWeight ?: avgWeight
                        sampleCount = prevForScope.sampleCount.toDouble()
                    }
                )
                Spacer(Modifier.height(10.dp))
            }
            FieldLabel("Average weight")
            QtyInput(
                value = avgWeight, onChange = { avgWeight = it; error = "" }, step = 0.5, min = 0.0, unit = "kg",
                presets = listOf(5.0, 10.0, 20.0, 40.0, 60.0, 100.0)
            )
            Spacer(Modifier.height(12.dp))
            FieldLabel("How many animals were weighed?")
            QtyInput(
                value = sampleCount, onChange = { sampleCount = it; error = "" }, step = 1.0, min = 0.0, integer = true,
                unit = "animals", presets = listOf(1.0, 5.0, 10.0, 20.0, 30.0, 50.0)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (sampleCount > 0.0) "Record the average of the animals you weighed — not the heaviest one. For example 10 pigs with a 42.5 kg average." else "Use + to add the number of animals, or type it.",
                fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint
            )
        } else {
            FieldLabel("Describe the sample")
            FarmaTextField(description, { description = it; error = "" }, if (type == "Feed sample") "e.g. Maize batch sample, 500 g" else "e.g. Water sample, pen 2", singleLine = false, minLines = 2, leading = if (type == "Feed sample") "🌾" else "🔬")
        }
        Spacer(Modifier.height(12.dp))
        DatePickerField("Date", date, { date = it; error = "" })
        Spacer(Modifier.height(10.dp))
        FarmaTextField(note, { note = it }, "Note (optional)", singleLine = false, minLines = 2)
        Spacer(Modifier.height(10.dp))
        PhotoField(photoPath, { photoPath = it })
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = if (type == "Weigh-in") "Save weigh-in" else "Save sample",
            onPrimary = {
                when {
                    type == "Weigh-in" && avgWeight <= 0.0 -> error = "Enter the average weight in kg. Use + or tap a preset."
                    type == "Weigh-in" && sampleCount <= 0.0 -> error = "Enter how many animals were weighed."
                    type != "Weigh-in" && description.isBlank() -> error = "Describe what was sampled."
                    date.isBlank() -> error = "Choose a date."
                    else -> {
                        val now = System.currentTimeMillis()
                        val sample = Sample(
                            id = Ids.newId(), farmId = farm.id, livestockId = scopeId, scopeLabel = scopeLabel,
                            type = type, avgWeight = if (type == "Weigh-in") avgWeight else null,
                            sampleCount = if (type == "Weigh-in") sampleCount.toInt() else 0,
                            description = description.trim(), date = date, note = note.trim(), photoPath = photoPath,
                            createdBy = store.actorName(), createdAt = now, updatedAt = now
                        )
                        val result = store.saveSample(sample)
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this sample."
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Saved on this phone. The next weigh-in of the same group compares itself with this one.", fontSize = 11.sp, color = FarmaColors.Faint)
    }
}
