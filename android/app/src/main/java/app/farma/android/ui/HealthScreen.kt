package app.farma.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Categories
import app.farma.android.data.Treatment
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers

@Composable
fun HealthScreen(
    store: FarmaStore, onBack: () -> Unit, onOpenModal: (FarmaModal) -> Unit, onAddMedicine: () -> Unit
) {
    val canRecord = store.canRecord
    val today = Dates.today()
    val medicines = store.items.filter { !it.archived && (it.category == Categories.MEDICINE || it.category == Categories.CHEMICAL) }
    val treatments = store.treatments.sortedWith(compareByDescending<Treatment> { it.date }.thenByDescending { it.createdAt })
    val followUpsDue = treatments.filter { it.followUpDue && it.followUpDate <= today }.sortedBy { it.followUpDate }
    val futureFollowUps = treatments.filter { it.followUpDue && it.followUpDate > today }.sortedBy { it.followUpDate }
    val withdrawals = treatments.filter { it.withdrawalDays > 0 && it.withdrawalEndDate.isNotBlank() && it.date <= today && it.withdrawalEndDate >= today }
        .sortedBy { it.withdrawalEndDate }

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            BackTitle("Health", onBack) {
                if (canRecord) {
                    SoftButton("Treat", onClick = { onOpenModal(FarmaModal.Treatment()) }, modifier = Modifier.width(96.dp))
                }
            }
            Spacer(Modifier.height(12.dp))

            if (canRecord && medicines.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.AmberSoft, border = null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("💊", fontSize = 22.sp)
                        Column(Modifier.weight(1f)) {
                            Text("Add a medicine to stock first", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = FarmaColors.Ink)
                            Text("Treatments take the medicine out of stock and use its withdrawal days.", fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    SoftButton("Add medicine", onClick = onAddMedicine, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
            }

            if (treatments.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null, padding = 0.dp) {
                    EmptyState(
                        emoji = "🩺", title = "Health records that follow through",
                        body = "Record a treatment, the medicine used, a follow-up date and a withdrawal period. Farma reminds you when the follow-up is due and deducts medicine from stock.",
                        actionText = if (canRecord && medicines.isNotEmpty()) "Treat an animal" else if (canRecord) "Add medicine" else null,
                        onAction = if (canRecord) ({ if (medicines.isEmpty()) onAddMedicine() else onOpenModal(FarmaModal.Treatment()) }) else null
                    )
                }
                return@Column
            }

            if (followUpsDue.isNotEmpty()) {
                SectionHeader("Follow-ups due")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    followUpsDue.forEach { tx ->
                        FarmaCard(containerColor = FarmaColors.RedSoft.copy(alpha = 0.5f), border = null, padding = 14.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                EmojiBadge("💊", size = 42.dp, background = FarmaColors.RedSoft)
                                Column(Modifier.weight(1f)) {
                                    Text("${tx.scopeLabel} · ${tx.diagnosis}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                    Text(
                                        if (tx.followUpDate < today) "Overdue — was due ${Dates.display(tx.followUpDate)}" else "Due today (${Dates.display(tx.followUpDate)})",
                                        fontSize = 12.sp, color = FarmaColors.Red, fontWeight = FontWeight.Medium
                                    )
                                    if (tx.medicineName.isNotBlank()) {
                                        Text("Last: ${tx.medicineName} ${Numbers.qty(tx.qtyUsed)} ${tx.unit}", fontSize = 12.sp, color = FarmaColors.Quiet)
                                    }
                                }
                            }
                            if (canRecord) {
                                Spacer(Modifier.height(10.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PrimaryButton("Follow up", onClick = { onOpenModal(FarmaModal.Treatment(tx.id)) }, modifier = Modifier.weight(1.2f))
                                    SoftButton("Mark done", onClick = { store.markFollowUpDone(tx.id) }, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }

            if (futureFollowUps.isNotEmpty()) {
                SectionHeader("Upcoming follow-ups")
                Spacer(Modifier.height(8.dp))
                FarmaCard(padding = 6.dp) {
                    futureFollowUps.forEach { tx ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("📅", fontSize = 17.sp)
                            Spacer(Modifier.width(9.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${tx.scopeLabel} · ${tx.diagnosis}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                                Text("Follow up on ${Dates.display(tx.followUpDate)}", fontSize = 12.sp, color = FarmaColors.Quiet)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }

            if (withdrawals.isNotEmpty()) {
                SectionHeader("Active withdrawals")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    withdrawals.forEach { tx ->
                        FarmaCard(containerColor = FarmaColors.AmberSoft.copy(alpha = 0.6f), border = null, padding = 13.dp, shape = RoundedCornerShape(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("⏳", fontSize = 21.sp)
                                Column(Modifier.weight(1f)) {
                                    Text("${tx.scopeLabel} · withdrawal until ${Dates.display(tx.withdrawalEndDate)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                    Text("${tx.medicineName} · treated ${Dates.display(tx.date)}", fontSize = 12.sp, color = FarmaColors.Quiet)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Withdrawal dates are calculated from the days entered for each treatment. Always follow the product label and your vet.", fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint)
                Spacer(Modifier.height(18.dp))
            }

            SectionHeader("Treatment history")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                treatments.forEach { tx ->
                    FarmaCard(padding = 13.dp, shape = RoundedCornerShape(20.dp)) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            EmojiBadge("💊", size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                Text("${tx.scopeLabel} · ${tx.diagnosis}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                Spacer(Modifier.height(3.dp))
                                Text("${Dates.display(tx.date)} · ${tx.medicineName} ${Numbers.qty(tx.qtyUsed)} ${tx.unit}", fontSize = 12.sp, color = FarmaColors.Quiet)
                                if (tx.doseNote.isNotBlank()) {
                                    Text("Dose: ${tx.doseNote}", fontSize = 12.sp, color = FarmaColors.Quiet)
                                }
                                if (tx.followUpDate.isNotBlank()) {
                                    Spacer(Modifier.height(5.dp))
                                    if (tx.followUpDone) StatusBadge("FOLLOW-UP DONE", FarmaColors.GreenSoft, FarmaColors.GreenDeep)
                                    else if (tx.followUpDate <= today) StatusBadge("FOLLOW-UP DUE ${Dates.short(tx.followUpDate)}", FarmaColors.RedSoft, FarmaColors.Red)
                                    else StatusBadge("FOLLOW-UP ${Dates.short(tx.followUpDate)}", FarmaColors.BlueSoft, FarmaColors.Blue)
                                }
                                if (tx.withdrawalDays > 0 && tx.withdrawalEndDate.isNotBlank()) {
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        if (tx.withdrawalEndDate >= today) "Withdrawal until ${Dates.display(tx.withdrawalEndDate)}" else "Withdrawal ended ${Dates.display(tx.withdrawalEndDate)}",
                                        fontSize = 11.sp, color = if (tx.withdrawalEndDate >= today) FarmaColors.Amber else FarmaColors.Faint, fontWeight = FontWeight.Medium
                                    )
                                }
                                if (tx.notes.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(tx.notes, fontSize = 12.sp, color = FarmaColors.Quiet, lineHeight = 16.sp)
                                }
                                if (tx.followUpOf.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text("Logged as a follow-up treatment", fontSize = 11.sp, color = FarmaColors.Faint)
                                }
                            }
                            if (tx.photoPath.isNotBlank()) PhotoThumb(tx.photoPath, size = 52.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Farma helps you keep records and remember follow-ups. It does not replace veterinary advice or medicine labels.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}
