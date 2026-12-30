package app.farma.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Operation
import app.farma.android.data.OperationStatus
import app.farma.android.domain.Dates
import app.farma.android.domain.OperationTemplates
import app.farma.android.domain.OperationTemplate
import app.farma.android.data.Treatment
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun CalendarScreen(store: FarmaStore, onBack: () -> Unit, onOpenModal: (FarmaModal) -> Unit, onOpenHealth: () -> Unit) {
    val canRecord = store.canRecord
    val today = Dates.today()
    var selectedDate by rememberSaveable { mutableStateOf(today) }
    val selected = Dates.parse(selectedDate) ?: LocalDate.now()
    val month = YearMonth.from(selected)
    val firstOfMonth = month.atDay(1)
    val startOffset = firstOfMonth.dayOfWeek.value - 1 // Monday first
    val daysInMonth = month.lengthOfMonth()
    val rows = ((startOffset + daysInMonth + 6) / 7).coerceAtLeast(1)

    val opsByDate = store.operations.groupBy { it.date }
    val followUpsByDate = store.treatments.filter { it.followUpDue }.groupBy { it.followUpDate }
    val selectedOps = (opsByDate[selectedDate] ?: emptyList()).sortedWith(
        compareBy<Operation> { if (it.status == OperationStatus.PENDING) 0 else 1 }.thenBy { it.activity }
    )
    val selectedFollowUps = (followUpsByDate[selectedDate] ?: emptyList())

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            BackTitle("Calendar", onBack) {
                if (selectedDate != today) PresetChip("Today", onClick = { selectedDate = today })
            }
            Spacer(Modifier.height(14.dp))

            FarmaCard(padding = 12.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    CircleStepButton(Icons.Rounded.ChevronLeft, { selectedDate = month.minusMonths(1).atDay(1).toString() }, contentDescription = "Previous month", size = 40.dp, container = FarmaColors.Side)
                    Text(Dates.monthTitle(firstOfMonth.toString()), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                    CircleStepButton(Icons.Rounded.ChevronRight, { selectedDate = month.plusMonths(1).atDay(1).toString() }, contentDescription = "Next month", size = 40.dp, container = FarmaColors.Side)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                        Text(d, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Faint)
                    }
                }
                Spacer(Modifier.height(4.dp))
                for (row in 0 until rows) {
                    Row(Modifier.fillMaxWidth()) {
                        for (col in 0 until 7) {
                            val index = row * 7 + col
                            val day = index - startOffset + 1
                            if (day in 1..daysInMonth) {
                                val iso = month.atDay(day).toString()
                                val isSelected = iso == selectedDate
                                val isToday = iso == today
                                val hasPendingOp = (opsByDate[iso] ?: emptyList()).any { it.status == OperationStatus.PENDING }
                                val hasDoneOp = (opsByDate[iso] ?: emptyList()).any { it.status != OperationStatus.PENDING }
                                val hasFollow = (followUpsByDate[iso] ?: emptyList()).isNotEmpty()
                                Box(
                                    Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(12.dp))
                                        .clickable { selectedDate = iso },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Box(
                                            Modifier.size(32.dp)
                                                .then(if (isToday && !isSelected) Modifier.border(1.dp, FarmaColors.Green, CircleShape) else Modifier)
                                                .clip(CircleShape).background(if (isSelected) FarmaColors.Green else Color.Transparent),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                day.toString(), fontSize = 13.sp,
                                                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) Color.White else FarmaColors.Ink
                                            )
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            if (hasPendingOp) Box(Modifier.size(4.dp).clip(CircleShape).background(FarmaColors.Green))
                                            else if (hasDoneOp) Box(Modifier.size(4.dp).clip(CircleShape).background(FarmaColors.Faint.copy(alpha = 0.5f)))
                                            if (hasFollow) Box(Modifier.size(4.dp).clip(CircleShape).background(FarmaColors.Red))
                                        }
                                    }
                                }
                            } else {
                                Spacer(Modifier.weight(1f).height(46.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot("Due activity", FarmaColors.Green)
                    LegendDot("Follow-up", FarmaColors.Red)
                    LegendDot("Done / skipped", FarmaColors.Faint.copy(alpha = 0.5f))
                }
            }
            Spacer(Modifier.height(18.dp))

            Text(Dates.long(selectedDate), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (selectedOps.isEmpty() && selectedFollowUps.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null) {
                    Text("Nothing planned for this day.", style = MaterialTheme.typography.bodyLarge, color = FarmaColors.Ink)
                    if (canRecord) {
                        Spacer(Modifier.height(3.dp))
                        Text("Pick a piggery routine below, or plan a custom activity.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    selectedOps.forEach { op -> OperationCard(op, canRecord, today, onOpenModal, store) }
                    selectedFollowUps.forEach { tx ->
                        FollowUpDayCard(tx) { onOpenHealth() }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))

            if (canRecord) {
                SectionHeader("Piggery routines")
                Spacer(Modifier.height(3.dp))
                Text(
                    "Best-practice starting points. Every date, scope and next date can be changed when you plan it.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                val defaultDate = if (selectedDate < today) today else selectedDate
                OperationTemplates.ALL.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { template ->
                            TemplateCard(template, Modifier.weight(1f)) {
                                onOpenModal(FarmaModal.OperationSchedule(template.key, defaultDate))
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(4.dp))
                SoftButton("＋ Plan a custom activity", onClick = { onOpenModal(FarmaModal.OperationSchedule("custom", defaultDate)) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text(
                    "Routine prompts are reminders, not veterinary advice. Follow product labels and your vet. Completing an activity with a next date creates the next reminder.",
                    fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
                )
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 10.sp, color = FarmaColors.Quiet)
    }
}

@Composable
private fun OperationCard(op: Operation, canRecord: Boolean, today: String, onOpenModal: (FarmaModal) -> Unit, store: FarmaStore) {
    val pending = op.status == OperationStatus.PENDING
    val overdue = pending && op.date < today
    FarmaCard(padding = 13.dp, shape = RoundedCornerShape(20.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            EmojiBadge(op.icon.ifBlank { "📋" }, size = 44.dp, background = if (pending && overdue) FarmaColors.AmberSoft else FarmaColors.GreenMist)
            Column(Modifier.weight(1f)) {
                Text(op.activity, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                Spacer(Modifier.height(2.dp))
                Text(op.scopeLabel, fontSize = 12.sp, color = FarmaColors.Quiet)
                if (op.nextDate.isNotBlank() && pending) {
                    Spacer(Modifier.height(3.dp))
                    Text("Next planned: ${Dates.display(op.nextDate)}", fontSize = 11.sp, color = FarmaColors.Faint)
                }
                if (op.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(op.notes, fontSize = 12.sp, color = FarmaColors.Quiet, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                when {
                    op.status == OperationStatus.DONE -> StatusBadge("DONE", FarmaColors.GreenSoft, FarmaColors.GreenDeep)
                    op.status == OperationStatus.SKIPPED -> StatusBadge("SKIPPED", FarmaColors.Side, FarmaColors.Quiet)
                    overdue -> StatusBadge("OVERDUE", FarmaColors.AmberSoft, FarmaColors.Amber)
                    else -> StatusBadge("DUE", FarmaColors.GreenMist, FarmaColors.GreenDeep)
                }
                Spacer(Modifier.height(5.dp))
                Text(Dates.short(op.date), fontSize = 11.sp, color = FarmaColors.Faint)
            }
        }
        if (pending && canRecord) {
            Spacer(Modifier.height(11.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton("Done", onClick = { onOpenModal(FarmaModal.OperationComplete(op.id)) }, modifier = Modifier.weight(1f))
                SoftButton("Move 1 day", onClick = {
                    val base = maxOf(op.date, today)
                    store.rescheduleOperation(op.id, Dates.addDays(base, 1))
                }, modifier = Modifier.weight(1.25f))
                PresetChip("Skip", onClick = { store.skipOperation(op.id) })
            }
        }
    }
}

@Composable
private fun FollowUpDayCard(tx: Treatment, onClick: () -> Unit) {
    FarmaCard(onClick = onClick, padding = 13.dp, shape = RoundedCornerShape(20.dp), containerColor = FarmaColors.RedSoft.copy(alpha = 0.45f), border = null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            EmojiBadge("💊", size = 42.dp, background = FarmaColors.RedSoft)
            Column(Modifier.weight(1f)) {
                Text("Follow-up: ${tx.scopeLabel}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                Text("${tx.diagnosis} · treated ${Dates.short(tx.date)}", fontSize = 12.sp, color = FarmaColors.Quiet)
                Text("Open Health to record the follow-up or mark it done.", fontSize = 11.sp, color = FarmaColors.Faint)
            }
            Text("›", fontSize = 24.sp, color = FarmaColors.Quiet)
        }
    }
}

@Composable
private fun TemplateCard(template: OperationTemplate, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FarmaCard(modifier = modifier.heightIn(min = 108.dp), onClick = onClick, padding = 10.dp, shape = RoundedCornerShape(18.dp)) {
        Text(template.icon, fontSize = 24.sp)
        Spacer(Modifier.height(5.dp))
        Text(template.name, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text(
            template.repeatDays?.let { if (it == 1) "Every day" else "Every $it days" } ?: "Manual next date",
            fontSize = 10.sp, color = FarmaColors.Faint, lineHeight = 13.sp
        )
    }
}
