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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.domain.Dates
import app.farma.android.domain.ReportBuilder

private data class ReportType(val key: String, val label: String, val emoji: String)

private val reportTypes = listOf(
    ReportType("daily", "Daily", "📋"),
    ReportType("stock", "Stock", "📦"),
    ReportType("health", "Health", "💊"),
    ReportType("activities", "Activities", "📅"),
    ReportType("samples", "Weigh-ins", "⚖️")
)

@Composable
fun ReportsScreen(store: FarmaStore, onBack: () -> Unit) {
    val farm = store.farm ?: return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val today = Dates.today()
    var type by rememberSaveable { mutableStateOf("daily") }
    var dailyDate by rememberSaveable { mutableStateOf(today) }
    var includeAlerts by rememberSaveable { mutableStateOf(true) }
    var includeSignature by rememberSaveable { mutableStateOf(true) }
    var copied by remember { mutableStateOf(false) }
    var shareMessage by remember { mutableStateOf("") }

    val report = remember(
        type, dailyDate, includeAlerts, includeSignature, farm, store.livestock, store.events, store.items,
        store.moves, store.feedings, store.operations, store.treatments, store.samples
    ) {
        when (type) {
            "stock" -> ReportBuilder.stockReport(farm, store.items, store.moves, today)
            "health" -> ReportBuilder.healthReport(farm, store.treatments, today)
            "activities" -> ReportBuilder.activitiesReport(farm, store.operations, today)
            "samples" -> ReportBuilder.samplesReport(farm, store.samples, today)
            else -> ReportBuilder.dailyReport(
                farm = farm, date = dailyDate, livestock = store.livestock, events = store.events,
                items = store.items, moves = store.moves, feedings = store.feedings,
                operations = store.operations, treatments = store.treatments,
                includeAlerts = includeAlerts, includeSignature = includeSignature
            )
        }
    }
    LaunchedEffect(report) { copied = false; shareMessage = "" }

    val selectedLabel = reportTypes.firstOrNull { it.key == type }?.label ?: "Daily"
    val subject = "Farma $selectedLabel report — ${farm.name}"

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            BackTitle("Reports", onBack)
            Spacer(Modifier.height(5.dp))
            Text("The day, ready to send. Works offline.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                reportTypes.forEach { rt ->
                    PresetChip("${rt.emoji} ${rt.label}", selected = type == rt.key, onClick = { type = rt.key; copied = false; shareMessage = "" })
                }
            }
            Spacer(Modifier.height(12.dp))

            if (type == "daily") {
                FarmaCard(padding = 12.dp, containerColor = FarmaColors.Surface) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        CircleStepButton(Icons.Rounded.ChevronLeft, { dailyDate = Dates.addDays(dailyDate, -1) }, contentDescription = "Previous day", size = 42.dp, container = FarmaColors.Side)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (dailyDate == today) "Today" else Dates.long(dailyDate), style = MaterialTheme.typography.titleMedium)
                            Text(Dates.display(dailyDate), fontSize = 12.sp, color = FarmaColors.Quiet)
                        }
                        CircleStepButton(Icons.Rounded.ChevronRight, { dailyDate = Dates.addDays(dailyDate, 1) }, contentDescription = "Next day", size = 42.dp, container = FarmaColors.Side)
                    }
                    if (dailyDate != today) {
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            PresetChip("Back to today", onClick = { dailyDate = today })
                        }
                    }
                }
                Spacer(Modifier.height(9.dp))
                FarmaCard(padding = 12.dp, containerColor = FarmaColors.Card, border = null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Add alerts & due work", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                            Text("Low stock, due activities, follow-ups and withdrawals", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Quiet)
                        }
                        Switch(
                            checked = includeAlerts, onCheckedChange = { includeAlerts = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FarmaColors.Green, uncheckedThumbColor = Color.White, uncheckedTrackColor = FarmaColors.Line, uncheckedBorderColor = FarmaColors.Line)
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Add Farma signature", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                            Text("A small “Recorded with Farma” line at the end", fontSize = 11.sp, color = FarmaColors.Quiet)
                        }
                        Switch(
                            checked = includeSignature, onCheckedChange = { includeSignature = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FarmaColors.Green, uncheckedThumbColor = Color.White, uncheckedTrackColor = FarmaColors.Line, uncheckedBorderColor = FarmaColors.Line)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                when (type) {
                    "stock" -> InfoBanner("Current stock on hand with low items marked. Corrections are in the stock ledger.", tone = BannerTone.INFO)
                    "health" -> InfoBanner("Follow-ups due, active withdrawal periods and recent treatments.", tone = BannerTone.INFO)
                    "activities" -> InfoBanner("Overdue, due today, the next 14 days and work finished in the last 7 days.", tone = BannerTone.INFO)
                    "samples" -> InfoBanner("Recent weigh-ins and samples, including average weights and sample sizes.", tone = BannerTone.INFO)
                }
                Spacer(Modifier.height(12.dp))
            }

            PrimaryButton("Share on WhatsApp", onClick = {
                val ok = ShareUtils.shareToWhatsApp(context, report, subject)
                shareMessage = if (ok) "" else "No app is available to share this report. Copy it instead."
            }, icon = Icons.Rounded.Share, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(9.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SoftButton(if (copied) "Copied ✓" else "Copy text", onClick = {
                    clipboard.setText(AnnotatedString(report))
                    copied = true
                }, modifier = Modifier.weight(1f))
                SoftButton("Back to today", onClick = { dailyDate = today }, modifier = Modifier.weight(1f), enabled = type == "daily" && dailyDate != today)
            }
            if (shareMessage.isNotBlank()) {
                Spacer(Modifier.height(9.dp))
                InfoBanner(shareMessage, tone = BannerTone.WARN)
            }
            Spacer(Modifier.height(14.dp))

            Text("Preview", style = MaterialTheme.typography.titleMedium, color = FarmaColors.Quiet)
            Spacer(Modifier.height(6.dp))
            FarmaCard(padding = 16.dp, containerColor = FarmaColors.Surface) {
                SelectionContainer {
                    Text(
                        report, fontSize = 13.5.sp, lineHeight = 20.sp, color = FarmaColors.Ink,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Sharing opens WhatsApp when it is installed; otherwise Android shows other apps that can send text. The report is generated from this phone and never needs the internet.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}
