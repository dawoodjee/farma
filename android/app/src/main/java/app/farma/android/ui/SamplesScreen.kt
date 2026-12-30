package app.farma.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Sample
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers

@Composable
fun SamplesScreen(store: FarmaStore, onBack: () -> Unit, onOpenModal: (FarmaModal) -> Unit) {
    val canRecord = store.canRecord
    val samples = store.samples.sortedWith(compareByDescending<Sample> { it.date }.thenByDescending { it.createdAt })

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            BackTitle("Weigh-ins & samples", onBack) {
                if (canRecord) SoftButton("Record", onClick = { onOpenModal(FarmaModal.Sample) }, modifier = Modifier.width(96.dp))
            }
            Spacer(Modifier.height(12.dp))

            if (samples.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null, padding = 0.dp) {
                    EmptyState(
                        emoji = "⚖️", title = "Track growth without guesswork",
                        body = "Weigh a sample of animals and record the average weight, how many you weighed and a photo. Record feed samples or other samples the same way.",
                        actionText = if (canRecord) "Record a weigh-in" else null,
                        onAction = if (canRecord) ({ onOpenModal(FarmaModal.Sample) }) else null
                    )
                }
                return@Column
            }

            SectionHeader("Latest samples")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                samples.forEach { s ->
                    val emoji = when (s.type) {
                        "Weigh-in" -> "⚖️"
                        "Feed sample" -> "🌾"
                        else -> "🔬"
                    }
                    val previous = if (s.type == "Weigh-in" && s.livestockId.isNotBlank()) {
                        samples.filter {
                            it.id != s.id && it.type == "Weigh-in" && it.livestockId == s.livestockId && it.avgWeight != null &&
                                (it.date < s.date || (it.date == s.date && it.createdAt < s.createdAt))
                        }.maxByOrNull { it.date + "_" + it.createdAt }
                    } else null
                    FarmaCard(padding = 13.dp, shape = RoundedCornerShape(20.dp)) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            EmojiBadge(emoji, size = 44.dp)
                            Column(Modifier.weight(1f)) {
                                Text("${s.scopeLabel} · ${s.type}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                Spacer(Modifier.height(3.dp))
                                Text(Dates.display(s.date), fontSize = 12.sp, color = FarmaColors.Quiet)
                                Spacer(Modifier.height(5.dp))
                                when (s.type) {
                                    "Weigh-in" -> {
                                        Text(
                                            buildString {
                                                append("${s.avgWeight?.let { Numbers.qty(it) } ?: "—"} kg average")
                                                if (s.sampleCount > 0) append(" · ${s.sampleCount} weighed")
                                            },
                                            fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.GreenDeep
                                        )
                                        if (previous?.avgWeight != null && s.avgWeight != null) {
                                            val delta = s.avgWeight - previous.avgWeight
                                            val sign = if (delta > 0) "+" else ""
                                            Text(
                                                "$sign${Numbers.qty(delta)} kg vs previous weigh-in (${Dates.short(previous.date)})",
                                                fontSize = 11.sp, color = if (delta >= 0) FarmaColors.GreenDark else FarmaColors.Amber, fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                    "Feed sample" -> Text(s.description, fontSize = 14.sp, color = FarmaColors.Ink, fontWeight = FontWeight.Medium)
                                    else -> Text(s.description, fontSize = 14.sp, color = FarmaColors.Ink, fontWeight = FontWeight.Medium)
                                }
                                if (s.note.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(s.note, fontSize = 12.sp, color = FarmaColors.Quiet, lineHeight = 16.sp)
                                }
                            }
                            if (s.photoPath.isNotBlank()) PhotoThumb(s.photoPath, size = 52.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Record the average weight of the animals you weighed, not the heaviest one. The next weigh-in compares itself with this one.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}
