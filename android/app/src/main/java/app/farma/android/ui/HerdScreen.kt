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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.EventTypes
import app.farma.android.data.Livestock
import app.farma.android.data.Species

@Composable
fun HerdScreen(store: FarmaStore, onOpenModal: (FarmaModal) -> Unit) {
    val canRecord = store.canRecord
    val active = store.livestock.filter { !it.archived }
    val totalAnimals = active.sumOf { it.count }
    val groups = active.sortedWith(compareBy<Livestock> { sp -> Species.ORDER.indexOf(sp.species).let { if (it < 0) 99 else it } }.thenBy { it.createdAt })
    val speciesTotals = LinkedHashMap<String, Int>()
    Species.ORDER.forEach { sp -> if (active.any { it.species == sp }) speciesTotals[sp] = active.filter { it.species == sp }.sumOf { it.count } }
    active.map { it.species }.filter { it !in speciesTotals }.distinct().sorted().forEach { sp ->
        speciesTotals[sp] = active.filter { it.species == sp }.sumOf { it.count }
    }
    val today = app.farma.android.domain.Dates.today()

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            ScreenTitle("Herd", subtitle = "$totalAnimals animals in ${active.size} groups") {
                if (canRecord) {
                    SoftButton("Add", onClick = { onOpenModal(FarmaModal.AddLivestock()) }, icon = Icons.Rounded.Add, modifier = Modifier.width(108.dp))
                }
            }
            Spacer(Modifier.height(14.dp))

            if (active.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null, padding = 0.dp) {
                    EmptyState(
                        emoji = "🐖", title = "Add your first animals",
                        body = "Make a group for a pen or herd, or add one animal with a tag. Births, deaths, sales and culling update counts automatically.",
                        actionText = if (canRecord) "Add animals" else null,
                        onAction = if (canRecord) ({ onOpenModal(FarmaModal.AddLivestock()) }) else null
                    )
                }
                return@Column
            }

            // Species totals, ordered the same way as the daily report.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                speciesTotals.forEach { (sp, count) ->
                    Surface(shape = RoundedCornerShape(16.dp), color = FarmaColors.Surface, border = androidx.compose.foundation.BorderStroke(1.dp, FarmaColors.Line)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(Species.emoji(sp), fontSize = 19.sp)
                            Spacer(Modifier.width(7.dp))
                            Column {
                                Text(sp, fontSize = 11.sp, color = FarmaColors.Quiet, fontWeight = FontWeight.Medium)
                                Text(count.toString(), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink, lineHeight = 21.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            if (canRecord) {
                SectionHeader("Record a change")
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EventTile("🐣", "Births", Modifier.weight(1f)) { onOpenModal(FarmaModal.CountEvent(EventTypes.BIRTH)) }
                    EventTile("🕊️", "Deaths", Modifier.weight(1f)) { onOpenModal(FarmaModal.CountEvent(EventTypes.MORTALITY)) }
                    EventTile("💰", "Sold", Modifier.weight(1f)) { onOpenModal(FarmaModal.CountEvent(EventTypes.SOLD)) }
                    EventTile("✂️", "Culled", Modifier.weight(1f)) { onOpenModal(FarmaModal.CountEvent(EventTypes.CULLED)) }
                }
                Spacer(Modifier.height(18.dp))
            }

            SectionHeader("Groups & animals")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                groups.forEach { animal ->
                    FarmaCard(
                        onClick = if (canRecord) ({ onOpenModal(FarmaModal.AddLivestock(animal.id, animal.species)) }) else null,
                        padding = 13.dp, shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            EmojiBadge(animal.species.let { Species.emoji(it) }, size = 48.dp)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    animal.displayName, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                    color = FarmaColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    listOfNotNull(
                                        animal.category.takeIf { it.isNotBlank() },
                                        if (animal.isIndividual) "Individual" else "Group",
                                        if (animal.count == 0 && !animal.isIndividual) "Empty" else null
                                    ).joinToString(" · "),
                                    fontSize = 12.sp, color = FarmaColors.Quiet
                                )
                                if (animal.tag.isNotBlank() && !animal.isIndividual) {
                                    Text("Tag ${animal.tag}", fontSize = 12.sp, color = FarmaColors.Faint)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    animal.count.toString(), fontSize = 25.sp, fontWeight = FontWeight.Bold,
                                    color = if (animal.count == 0) FarmaColors.Faint else FarmaColors.Ink, lineHeight = 28.sp
                                )
                                Text(if (animal.isIndividual) "animal" else "animals", fontSize = 11.sp, color = FarmaColors.Quiet)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Counts change through events, so the daily report adds up. Tap a group to edit its name, tag or photo.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}

@Composable
private fun EventTile(emoji: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FarmaCard(modifier = modifier, onClick = onClick, padding = 10.dp, shape = RoundedCornerShape(18.dp)) {
        Text(emoji, fontSize = 23.sp)
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink, maxLines = 1)
    }
}
