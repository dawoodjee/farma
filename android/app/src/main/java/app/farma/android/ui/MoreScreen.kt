package app.farma.android.ui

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.BuildConfig
import app.farma.android.FarmaStore

@Composable
fun MoreScreen(
    store: FarmaStore, onOpenSub: (SubScreen) -> Unit, onOpenAccount: () -> Unit
) {
    val account = store.activeAccount ?: return
    val farm = store.farm ?: return

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            ScreenTitle("More", subtitle = "Reports, team and settings")
            Spacer(Modifier.height(14.dp))

            FarmaCard(onClick = onOpenAccount, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(FarmaColors.GreenSoft), contentAlignment = Alignment.Center) {
                        Text(account.displayName.trim().firstOrNull()?.uppercase() ?: "F", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = FarmaColors.GreenDeep)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(account.displayName, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                        Spacer(Modifier.height(2.dp))
                        Text("${account.role} · ${farm.name}", fontSize = 12.sp, color = FarmaColors.Quiet)
                        Spacer(Modifier.height(5.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusBadge(
                                if (account.isConnected) "FRAPPE CONNECTED" else "ON THIS PHONE ONLY",
                                if (account.isConnected) FarmaColors.GreenSoft else FarmaColors.Side,
                                if (account.isConnected) FarmaColors.GreenDeep else FarmaColors.Quiet
                            )
                        }
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = FarmaColors.Faint)
                }
            }
            Spacer(Modifier.height(12.dp))

            // The viral loop: one obvious way to send the day.
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF14532D), Color(0xFF16A34A))))
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { onOpenSub(SubScreen.REPORTS) }
                    .padding(17.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("📋", fontSize = 32.sp)
                    Column(Modifier.weight(1f)) {
                        Text("Share today's report", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text("Livestock, feed balance and feed used — ready for WhatsApp.", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Text("›", color = Color.White, fontSize = 28.sp)
                }
            }
            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreTile("📅", "Calendar", "Routines, due dates\n& follow-ups", Modifier.weight(1f)) { onOpenSub(SubScreen.CALENDAR) }
                MoreTile("💊", "Health", "Treatments, follow-ups\n& withdrawals", Modifier.weight(1f)) { onOpenSub(SubScreen.HEALTH) }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreTile("⚖️", "Weigh-ins", "Weights & samples\nwith photos", Modifier.weight(1f)) { onOpenSub(SubScreen.SAMPLES) }
                MoreTile("👥", "Team & accounts", "Switch farms, invite\nwith a farm code", Modifier.weight(1f)) { onOpenAccount() }
            }
            Spacer(Modifier.height(10.dp))
            FarmaCard(onClick = { onOpenSub(SubScreen.SETTINGS) }, padding = 14.dp, shape = RoundedCornerShape(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    EmojiBadge("⚙️", size = 44.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Settings & sync", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                        Spacer(Modifier.height(2.dp))
                        Text("Farm lead settings, Frappe connection, reminders and updates", fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = FarmaColors.Faint)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Farma ${BuildConfig.VERSION_NAME.removeSuffix("-test")} · Free & open source under GPL-3.0.\nWorks offline first; connect to Frappe when your farm is ready.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}

@Composable
private fun MoreTile(emoji: String, title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FarmaCard(modifier = modifier, onClick = onClick, padding = 14.dp, shape = RoundedCornerShape(20.dp)) {
        EmojiBadge(emoji, size = 42.dp)
        Spacer(Modifier.height(9.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
    }
}
