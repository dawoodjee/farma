package app.farma.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Categories
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers

@Composable
fun FeedScreen(store: FarmaStore, onOpenModal: (FarmaModal) -> Unit) {
    val canRecord = store.canRecord
    val today = Dates.today()
    var selectedDate by rememberSaveable { mutableStateOf(today) }
    val dayFeedings = store.feedings.filter { it.date == selectedDate }.sortedByDescending { it.createdAt }
    val feedItems = store.items.filter { !it.archived && it.category == Categories.FEED }
    val rations = store.rations.sortedBy { it.createdAt }
    val mixes = store.mixBatches.sortedWith(compareByDescending<app.farma.android.data.MixBatch> { it.date }.thenByDescending { it.createdAt })

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            ScreenTitle("Feed", subtitle = "Mix rations and record daily feeding")
            Spacer(Modifier.height(14.dp))

            if (canRecord) {
                PrimaryButton(
                    "Feed now", onClick = { onOpenModal(FarmaModal.FeedNow(selectedDate)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
            }

            // Feed on hand, in the order the owner added the items.
            if (feedItems.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    feedItems.forEach { item ->
                        val balance = store.balances[item.id] ?: 0.0
                        val low = balance < 0.0 || (item.reorderLevel > 0.0 && balance <= item.reorderLevel)
                        Surface(
                            onClick = { onOpenModal(FarmaModal.ItemSheet(item.id, "")) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (low) FarmaColors.AmberSoft else FarmaColors.Surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (low) FarmaColors.Amber.copy(alpha = 0.25f) else FarmaColors.Line)
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(item.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    "${Numbers.qty(balance)} ${item.unit}${if (low) " · low" else ""}",
                                    fontSize = 11.sp, color = if (low) FarmaColors.Amber else FarmaColors.Quiet, fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // Daily log with a simple day stepper (no calendar hunting for low-literacy users).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Feed log", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (selectedDate == today) "Today · ${Dates.display(selectedDate)}" else Dates.long(selectedDate),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CircleStepButton(Icons.Rounded.ChevronLeft, { selectedDate = Dates.addDays(selectedDate, -1) }, contentDescription = "Previous day", size = 42.dp, container = FarmaColors.Surface)
                    if (selectedDate != today) {
                        PresetChip("Today", onClick = { selectedDate = today })
                    }
                    CircleStepButton(Icons.Rounded.ChevronRight, { selectedDate = Dates.addDays(selectedDate, 1) }, contentDescription = "Next day", size = 42.dp, container = FarmaColors.Surface)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (dayFeedings.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null) {
                    Text(
                        if (selectedDate == today) "No feed recorded today yet." else "No feed recorded on this day.",
                        style = MaterialTheme.typography.bodyLarge, color = FarmaColors.Ink
                    )
                    if (canRecord) {
                        Spacer(Modifier.height(4.dp))
                        Text("Tap Feed now, pick the group and the feed, then use + and − for the amount.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                FarmaCard(padding = 6.dp) {
                    dayFeedings.forEachIndexed { idx, feeding ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            EmojiBadge("🌾", size = 38.dp)
                            Column(Modifier.weight(1f)) {
                                Text(feeding.livestockName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${feeding.feedItemName} · ${feeding.meal}", fontSize = 12.sp, color = FarmaColors.Quiet)
                            }
                            Text("${Numbers.qty(feeding.qty)} ${feeding.unit}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                        }
                        if (idx < dayFeedings.lastIndex) HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                    Text(
                        "Total: ${Numbers.qty(dayFeedings.sumOf { it.qty })} feed units in ${dayFeedings.size} record${if (dayFeedings.size == 1) "" else "s"}",
                        fontSize = 12.sp, color = FarmaColors.Faint, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))

            SectionHeader(
                "Rations", actionLabel = if (canRecord) "New ration" else null,
                onAction = if (canRecord) ({ onOpenModal(FarmaModal.EditRation()) }) else null
            )
            Spacer(Modifier.height(8.dp))
            if (rations.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null) {
                    Text("Save your mixing ratio once", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Add the ingredients and their parts (for example 60 maize, 30 concentrate, 10 pellet). Then record each mix and Farma works out how much of each ingredient was used.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (canRecord) {
                        Spacer(Modifier.height(12.dp))
                        SoftButton("Create a ration", onClick = { onOpenModal(FarmaModal.EditRation()) }, modifier = Modifier.fillMaxWidth())
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rations.forEach { ration ->
                        FarmaCard(padding = 14.dp) {
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                                EmojiBadge("🥣", size = 44.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(ration.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                    Spacer(Modifier.height(2.dp))
                                    Text("Makes ${ration.outputItemName}", fontSize = 12.sp, color = FarmaColors.Quiet)
                                    Spacer(Modifier.height(7.dp))
                                    Text(
                                        ration.components.joinToString(" · ") { "${it.itemName} ${Numbers.qty(it.parts)}" },
                                        fontSize = 13.sp, lineHeight = 18.sp, color = FarmaColors.Ink, fontWeight = FontWeight.Medium
                                    )
                                    if (ration.notes.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(ration.notes, fontSize = 12.sp, color = FarmaColors.Faint, lineHeight = 16.sp)
                                    }
                                }
                            }
                            if (canRecord) {
                                Spacer(Modifier.height(11.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PrimaryButton("Mix batch", onClick = { onOpenModal(FarmaModal.Mix(ration.id)) }, enabled = ration.components.isNotEmpty(), modifier = Modifier.weight(1f))
                                    SoftButton("Edit", onClick = { onOpenModal(FarmaModal.EditRation(ration.id)) }, modifier = Modifier.width(92.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (mixes.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                SectionHeader("Recent mixes")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    mixes.take(6).forEach { mix ->
                        FarmaCard(padding = 13.dp, shape = RoundedCornerShape(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${Numbers.qty(mix.outputQty)} ${mix.outputUnit} · ${mix.outputItemName}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                    Spacer(Modifier.height(2.dp))
                                    Text("${mix.rationName} · ${Dates.display(mix.date)}", fontSize = 12.sp, color = FarmaColors.Quiet)
                                }
                                PresetChip("${Dates.short(mix.date)}", onClick = { onOpenModal(FarmaModal.ItemSheet(mix.outputItemId, "")) })
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                mix.components.joinToString(" · ") { "${it.itemName} ${Numbers.qty(it.qty)}" },
                                fontSize = 12.sp, color = FarmaColors.Quiet
                            )
                        }
                    }
                    if (mixes.size > 6) {
                        Text("Showing the 6 most recent mixes.", fontSize = 12.sp, color = FarmaColors.Faint)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "A mix moves stock from ingredients into the feed it makes. Only daily feed logs count as feed used today in the report.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}
