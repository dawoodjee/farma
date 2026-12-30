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
import app.farma.android.data.OperationStatus
import app.farma.android.domain.Dates
import app.farma.android.domain.OperationTemplates

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OperationScheduleSheet(store: FarmaStore, modal: FarmaModal.OperationSchedule, onDismiss: () -> Unit) {
    val farm = store.farm ?: return
    val template = OperationTemplates.find(modal.templateKey)
    val animals = store.livestock.filter { !it.archived }
    val today = Dates.today()
    var activity by remember { mutableStateOf(template?.name ?: "") }
    var date by remember { mutableStateOf(modal.date.ifBlank { today }.let { if (it < today) today else it }) }
    var scopeId by remember { mutableStateOf("") }
    var scopeLabel by remember { mutableStateOf("Whole farm") }
    var repeatOn by remember { mutableStateOf(template?.repeatDays != null) }
    var repeatDays by remember { mutableStateOf(template?.repeatDays ?: 7) }
    var nextDate by remember {
        mutableStateOf(if (template?.repeatDays != null) Dates.addDays(modal.date.ifBlank { today }.let { if (it < today) today else it }, template.repeatDays.toLong()) else "")
    }
    var notes by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    FarmaSheet(
        title = if (template == null) "Plan a custom activity" else "Plan ${template.name}", onDismiss = onDismiss,
        subtitle = "Set the activity, scope, date and next date. Everything can be changed for your farm."
    ) {
        if (!store.canRecord) {
            InfoBanner("View-only account. Ask the farm lead if you need to plan activities.", tone = BannerTone.WARN)
            SheetActions("Close", onDismiss, onCancel = null)
            return@FarmaSheet
        }
        if (template != null) {
            InfoBanner(template.hint, tone = BannerTone.GOOD)
            Spacer(Modifier.height(10.dp))
        }
        FieldLabel("Activity")
        FarmaTextField(activity, { activity = it; error = "" }, if (template == null) "e.g. Move pigs to pen B" else "Activity name", leading = template?.icon ?: "📝")
        Spacer(Modifier.height(12.dp))

        FieldLabel("Scope — who or where?")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetChip("🏡 Whole farm", selected = scopeId.isBlank(), onClick = { scopeId = ""; scopeLabel = "Whole farm"; error = "" })
            animals.forEach { animal ->
                PresetChip("${animal.emoji} ${animal.displayName}", selected = scopeId == animal.id, onClick = { scopeId = animal.id; scopeLabel = animal.displayName; error = "" })
            }
        }
        Spacer(Modifier.height(12.dp))

        DatePickerField("Date", date, { newDate ->
            date = newDate
            if (repeatOn) nextDate = Dates.addDays(newDate, repeatDays.toLong())
            error = ""
        })
        Spacer(Modifier.height(10.dp))

        PresetChip(
            if (repeatOn) "🔁 Repeats — next one is planned" else "1️⃣ One-off activity",
            selected = repeatOn,
            onClick = {
                repeatOn = !repeatOn
                nextDate = if (repeatOn) Dates.addDays(date, repeatDays.toLong()) else ""
                error = ""
            }
        )
        if (repeatOn) {
            Spacer(Modifier.height(10.dp))
            FieldLabel("Repeat every (days)")
            QtyInput(
                value = repeatDays.toDouble(), onChange = { v ->
                    repeatDays = v.toInt().coerceAtLeast(1)
                    nextDate = Dates.addDays(date, repeatDays.toLong())
                    error = ""
                }, step = 1.0, min = 1.0, integer = true, unit = "days",
                presets = listOf(1.0, 7.0, 14.0, 30.0, 90.0)
            )
            Spacer(Modifier.height(10.dp))
            DatePickerField("Next date", nextDate, { nextDate = it; error = "" }, placeholder = "Choose the next date")
            Spacer(Modifier.height(4.dp))
            Text("When you mark this one done, the next reminder is created for this date. It will repeat every $repeatDays day${if (repeatDays == 1) "" else "s"}.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
        } else {
            Spacer(Modifier.height(4.dp))
            Text("One-off activity: nothing else is planned when you mark it done.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
        }
        Spacer(Modifier.height(12.dp))
        FarmaTextField(notes, { notes = it }, "Notes (optional) — product, batch, pen, reminder", singleLine = false, minLines = 2)
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = "Save to calendar",
            onPrimary = {
                when {
                    activity.isBlank() -> error = "Give this activity a name."
                    date.isBlank() -> error = "Choose the date."
                    repeatOn && nextDate.isBlank() -> error = "Choose the next date, or make this a one-off activity."
                    repeatOn && nextDate <= date -> error = "The next date should be after this activity's date."
                    else -> {
                        val result = store.scheduleOperation(
                            templateKey = template?.key ?: "custom", activity = activity, icon = template?.icon ?: "📝",
                            scopeType = if (scopeId.isBlank()) "farm" else "livestock", scopeId = scopeId,
                            scopeLabel = scopeLabel, date = date, nextDate = if (repeatOn) nextDate else "",
                            repeatDays = if (repeatOn) repeatDays else null, notes = notes
                        )
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not save this activity."
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Routine prompts are reminders, not veterinary advice. Follow product labels and your vet.", fontSize = 11.sp, color = FarmaColors.Faint)
    }
}

@Composable
fun OperationCompleteSheet(store: FarmaStore, modal: FarmaModal.OperationComplete, onDismiss: () -> Unit) {
    val op = store.operations.firstOrNull { it.id == modal.opId }
    var note by remember { mutableStateOf("") }
    var photoPath by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    if (op == null) {
        FarmaSheet("Activity", onDismiss) {
            InfoBanner("This activity is no longer on the calendar.", tone = BannerTone.WARN)
            SheetActions("Close", onDismiss, onCancel = null)
        }
        return
    }
    if (op.status != OperationStatus.PENDING) {
        FarmaSheet("Activity", onDismiss) {
            InfoBanner("This activity is already marked ${op.status.lowercase()}.", tone = BannerTone.INFO)
            SheetActions("Close", onDismiss, onCancel = null)
        }
        return
    }
    var planNext by remember { mutableStateOf(op.nextDate.isNotBlank() || op.repeatDays != null) }
    var nextDate by remember {
        mutableStateOf(
            op.nextDate.ifBlank {
                op.repeatDays?.let { Dates.addDays(maxOf(op.date, Dates.today()), it.toLong()) } ?: Dates.addDays(maxOf(op.date, Dates.today()), 7)
            }
        )
    }

    FarmaSheet(title = "Mark activity done", onDismiss = onDismiss, subtitle = "Record what happened and plan the next one if needed.") {
        FarmaCard(containerColor = FarmaColors.GreenMist, border = null, padding = 13.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                EmojiBadge(op.icon.ifBlank { "📋" }, size = 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(op.activity, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                    Text("${op.scopeLabel} · ${Dates.display(op.date)}", fontSize = 12.sp, color = FarmaColors.Quiet)
                    if (op.notes.isNotBlank()) Text(op.notes, fontSize = 12.sp, color = FarmaColors.Quiet, lineHeight = 16.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FieldLabel("What happened? (optional)")
        FarmaTextField(note, { note = it }, "e.g. Dewormed sows, product and batch", singleLine = false, minLines = 2)
        Spacer(Modifier.height(10.dp))
        PhotoField(photoPath, { photoPath = it })
        Spacer(Modifier.height(12.dp))
        PresetChip(
            if (planNext) "🔁 Next one is planned" else "No next activity",
            selected = planNext,
            onClick = { planNext = !planNext; error = "" }
        )
        if (planNext) {
            Spacer(Modifier.height(10.dp))
            DatePickerField("Next date", nextDate, { nextDate = it; error = "" }, placeholder = "Choose the next date")
            Spacer(Modifier.height(4.dp))
            Text(
                if (op.repeatDays != null) "The next reminder is created for this date and will repeat every ${op.repeatDays} days."
                else "The next reminder is created for this date.",
                fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint
            )
        }
        if (error.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        SheetActions(
            primaryText = "Mark as done",
            onPrimary = {
                when {
                    planNext && nextDate.isBlank() -> error = "Choose the next date, or turn off the next activity."
                    planNext && nextDate <= op.date -> error = "The next date should be after the activity date."
                    else -> {
                        val result = store.completeOperation(op.id, note, photoPath, if (planNext) nextDate else "")
                        if (result.isSuccess) onDismiss() else error = result.exceptionOrNull()?.message ?: "Could not complete this activity."
                    }
                }
            },
            onCancel = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Text("Completing keeps the record and moves the routine forward. To skip instead, close this and tap Skip on the activity card.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
    }
}
