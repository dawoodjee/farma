package app.farma.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.farma.android.FarmaStore
import app.farma.android.data.Categories
import app.farma.android.domain.AlertKind
import app.farma.android.domain.Dates
import app.farma.android.domain.FarmAlert
import app.farma.android.domain.Numbers
import app.farma.android.domain.ReportBuilder
import app.farma.android.notify.Reminders
import java.time.LocalTime

@Composable
fun HomeScreen(
    store: FarmaStore,
    onOpenTab: (MainTab) -> Unit,
    onOpenSub: (SubScreen) -> Unit,
    onOpenModal: (FarmaModal) -> Unit,
    onOpenAccount: () -> Unit
) {
    val context = LocalContext.current
    val farm = store.farm ?: return
    val account = store.activeAccount ?: return
    val today = Dates.today()
    val canRecord = store.canRecord

    val activeAnimals = store.livestock.filter { !it.archived }
    val totalAnimals = activeAnimals.sumOf { it.count }
    val feedItems = store.items.filter { !it.archived && it.category == Categories.FEED }
    val todayFeedings = store.feedings.filter { it.date == today }
    val feedTotal = todayFeedings.sumOf { it.qty }
    val feedInBags = feedItems.isEmpty() || feedItems.all { it.unit.equals("Bag", ignoreCase = true) }
    val alerts = ReportBuilder.alerts(
        store.items, store.moves, store.operations, store.treatments, today
    )
    val dueNow = alerts.count { it.kind == AlertKind.TASK || it.kind == AlertKind.FOLLOW_UP }
    val homeAlerts = alerts.sortedWith(
        compareBy<FarmAlert> {
            when (it.kind) {
                AlertKind.FOLLOW_UP -> 0; AlertKind.TASK -> 1; AlertKind.WITHDRAWAL -> 2; AlertKind.LOW_STOCK -> 3
            }
        }.thenBy { it.title }
    )

    var notifGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= 33) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifGranted = granted
        if (granted) Reminders.schedule(context)
    }

    val hasAnimals = activeAnimals.isNotEmpty()
    val hasFeedItems = feedItems.isNotEmpty()
    val feedInStock = feedItems.any { (store.balances[it.id] ?: 0.0) > 0.0 }
    val showSetup = canRecord && (!hasAnimals || (!hasFeedItems && store.feedings.isEmpty()))
    val greeting = when (LocalTime.now().hour) {
        in 0..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
    val sampleFarm = farm.name == "Sample Farm"

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 24.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FarmaWordmark()
                Surface(
                    onClick = onOpenAccount, shape = CircleShape, color = FarmaColors.GreenMist,
                    border = androidx.compose.foundation.BorderStroke(1.dp, FarmaColors.GreenSoft),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            account.displayName.trim().firstOrNull()?.uppercase() ?: "F",
                            fontWeight = FontWeight.Bold, fontSize = 17.sp, color = FarmaColors.GreenDeep
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(farm.name, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(3.dp))
            Text("$greeting, ${account.displayName} · ${Dates.long(today)}", style = MaterialTheme.typography.bodyMedium)
            if (sampleFarm) {
                Spacer(Modifier.height(10.dp))
                InfoBanner("Sample farm — explore freely. These numbers recreate the example daily report.", tone = BannerTone.GOOD)
            }
            if (!canRecord) {
                Spacer(Modifier.height(10.dp))
                InfoBanner("View-only account. Ask the farm lead if you need to record something.", tone = BannerTone.WARN)
            }
            Spacer(Modifier.height(14.dp))

            // Calm dark-green anchor card with the three numbers that matter today.
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF14532D), Color(0xFF16A34A)))).padding(18.dp)
            ) {
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Today at a glance", color = Color.White.copy(alpha = 0.86f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(Dates.short(today), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        HeroStat("🐖", totalAnimals.toString(), "animals", Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(46.dp).background(Color.White.copy(alpha = 0.18f)))
                        HeroStat(
                            "🌾", if (todayFeedings.isEmpty()) "0" else Numbers.qty(feedTotal),
                            if (feedInBags) "bags fed" else "feed used", Modifier.weight(1f)
                        )
                        Box(Modifier.width(1.dp).height(46.dp).background(Color.White.copy(alpha = 0.18f)))
                        HeroStat("📋", dueNow.toString(), "need action", Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (canRecord) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        "Feed now", onClick = { onOpenModal(FarmaModal.FeedNow(today)) },
                        modifier = Modifier.weight(1.15f)
                    )
                    SoftButton(
                        "Day report", onClick = { onOpenSub(SubScreen.REPORTS) },
                        icon = Icons.Rounded.Share, modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    QuickTile("🔢", "Count\nchange", Modifier.weight(1f)) { onOpenModal(FarmaModal.CountEvent()) }
                    QuickTile("💊", "Treatment", Modifier.weight(1f)) { onOpenModal(FarmaModal.Treatment()) }
                    QuickTile("⚖️", "Weigh-in", Modifier.weight(1f)) { onOpenModal(FarmaModal.Sample) }
                    QuickTile("📅", "Calendar", Modifier.weight(1f)) { onOpenSub(SubScreen.CALENDAR) }
                }
                Spacer(Modifier.height(20.dp))
            }

            if (showSetup) {
                FarmaCard(containerColor = FarmaColors.GreenMist, border = null) {
                    Text("Get started", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(3.dp))
                    Text("Three small steps and your first daily report is ready.", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    SetupStep(
                        number = "1", emoji = "🐖", title = "Add your animals", subtitle = "A group, pen or one animal",
                        done = hasAnimals, enabled = !hasAnimals
                    ) { onOpenModal(FarmaModal.AddLivestock()) }
                    HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(vertical = 8.dp))
                    SetupStep(
                        number = "2", emoji = "🌾", title = "Add feed items and stock",
                        subtitle = if (!hasFeedItems) "Maize, No. 3, Weaner, Grower…" else "Add stock to your feed items",
                        done = hasFeedItems && feedInStock, enabled = !(hasFeedItems && feedInStock)
                    ) {
                        if (!hasFeedItems) onOpenModal(FarmaModal.ItemSheet(null, Categories.FEED)) else onOpenTab(MainTab.STOCK)
                    }
                    HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(vertical = 8.dp))
                    SetupStep(
                        number = "3", emoji = "🥣", title = "Record today's feed", subtitle = "Use + and −, then share your report",
                        done = store.feedings.isNotEmpty(), enabled = hasAnimals && hasFeedItems
                    ) { onOpenTab(MainTab.FEED) }
                }
                Spacer(Modifier.height(20.dp))
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Needs attention", style = MaterialTheme.typography.titleLarge)
                if (alerts.isNotEmpty()) {
                    StatusBadge(alerts.size.toString(), FarmaColors.AmberSoft, FarmaColors.Amber)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (homeAlerts.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.GreenMist, border = null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("✅", fontSize = 22.sp)
                        Column {
                            Text("All clear for today", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = FarmaColors.Ink)
                            Text("No due activities, follow-ups or low stock.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                FarmaCard(padding = 6.dp) {
                    homeAlerts.take(5).forEachIndexed { idx, alert ->
                        AlertRow(alert) {
                            when (alert.kind) {
                                AlertKind.LOW_STOCK -> onOpenModal(FarmaModal.ItemSheet(alert.refId, ""))
                                AlertKind.TASK -> onOpenSub(SubScreen.CALENDAR)
                                AlertKind.FOLLOW_UP, AlertKind.WITHDRAWAL -> onOpenSub(SubScreen.HEALTH)
                            }
                        }
                        if (idx < homeAlerts.take(5).lastIndex) HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                    if (homeAlerts.size > 5) {
                        Text(
                            "and ${homeAlerts.size - 5} more · see Calendar, Health and Stock",
                            fontSize = 12.sp, color = FarmaColors.Faint, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }
                if (!notifGranted && Build.VERSION.SDK_INT >= 33) {
                    Spacer(Modifier.height(8.dp))
                    PresetChip("🔔 Turn on daily reminders", onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) })
                }
            }

            if (todayFeedings.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                SectionHeader(
                    "Today's feed", actionLabel = if (canRecord) "Feed again" else null,
                    onAction = if (canRecord) ({ onOpenModal(FarmaModal.FeedNow(today)) }) else null
                )
                Spacer(Modifier.height(8.dp))
                FarmaCard(padding = 6.dp) {
                    todayFeedings.sortedByDescending { it.createdAt }.take(4).forEachIndexed { idx, feeding ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            EmojiBadge("🌾", size = 36.dp)
                            Column(Modifier.weight(1f)) {
                                Text(feeding.livestockName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = FarmaColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${feeding.feedItemName} · ${feeding.meal}", fontSize = 12.sp, color = FarmaColors.Quiet)
                            }
                            Text("${Numbers.qty(feeding.qty)} ${feeding.unit}", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = FarmaColors.Ink)
                        }
                        if (idx < minOf(4, todayFeedings.size) - 1) HorizontalDivider(color = FarmaColors.Line, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                    if (todayFeedings.size > 4) {
                        Text("+${todayFeedings.size - 4} more on the Feed tab", fontSize = 12.sp, color = FarmaColors.Faint, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun HeroStat(emoji: String, value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 20.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, maxLines = 1)
        Text(label, color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun QuickTile(emoji: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FarmaCard(modifier = modifier, onClick = onClick, padding = 10.dp, shape = RoundedCornerShape(18.dp)) {
        Text(emoji, fontSize = 23.sp)
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink, maxLines = 2)
    }
}

@Composable
private fun SetupStep(number: String, emoji: String, title: String, subtitle: String, done: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled && !done, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(if (done) FarmaColors.Green else FarmaColors.Surface), contentAlignment = Alignment.Center) {
            Text(if (done) "✓" else number, color = if (done) Color.White else FarmaColors.GreenDeep, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Text(emoji, fontSize = 21.sp)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (done) FarmaColors.Quiet else FarmaColors.Ink, textDecoration = if (done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
            Text(subtitle, fontSize = 12.sp, color = FarmaColors.Quiet)
        }
        if (!done) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = if (enabled) FarmaColors.GreenDark else FarmaColors.Faint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AlertRow(alert: FarmAlert, onClick: () -> Unit) {
    val emoji = when (alert.kind) {
        AlertKind.LOW_STOCK -> "📦"
        AlertKind.TASK -> "📅"
        AlertKind.FOLLOW_UP -> "💊"
        AlertKind.WITHDRAWAL -> "⏳"
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        EmojiBadge(emoji, size = 36.dp, background = when (alert.kind) {
            AlertKind.LOW_STOCK -> FarmaColors.AmberSoft
            AlertKind.TASK -> FarmaColors.BlueSoft
            AlertKind.FOLLOW_UP -> FarmaColors.RedSoft
            AlertKind.WITHDRAWAL -> FarmaColors.AmberSoft
        })
        Column(Modifier.weight(1f)) {
            Text(alert.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(alert.detail, fontSize = 12.sp, color = FarmaColors.Quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = FarmaColors.Faint, modifier = Modifier.size(18.dp))
    }
}
