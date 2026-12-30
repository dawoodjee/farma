package app.farma.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Roles

@Composable
fun AccountSheet(
    store: FarmaStore,
    onDismiss: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val current = store.activeAccount
    val farm = store.farm
    val farmNameFor: (app.farma.android.data.Account) -> String = { acc ->
        acc.farmName.ifBlank { if (acc.farmId == current?.farmId) (farm?.name ?: "Farm") else "Farm" }
    }
    FarmaSheet(title = "Accounts & team", onDismiss = onDismiss, subtitle = "Switch farms or add another account") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            store.accounts.forEach { acc ->
                val active = acc.id == current?.id
                FarmaCard(
                    onClick = if (active) null else ({ onSwitchAccount(acc.id) }),
                    containerColor = if (active) FarmaColors.GreenMist else FarmaColors.Surface,
                    border = if (active) FarmaColors.Green.copy(alpha = 0.35f) else FarmaColors.Line,
                    padding = 13.dp, shape = RoundedCornerShape(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        EmojiBadge(acc.displayName.trim().firstOrNull()?.uppercase() ?: "F", size = 42.dp, background = if (active) FarmaColors.GreenSoft else FarmaColors.Side)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(acc.displayName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                                if (active) StatusBadge("ACTIVE", FarmaColors.Green, androidx.compose.ui.graphics.Color.White)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text("${farmNameFor(acc)} · ${acc.role}", fontSize = 12.sp, color = FarmaColors.Quiet)
                            Spacer(Modifier.height(4.dp))
                            StatusBadge(
                                if (acc.isConnected) "FRAPPE CONNECTED" else "ON THIS PHONE ONLY",
                                if (acc.isConnected) FarmaColors.GreenSoft else FarmaColors.Side,
                                if (acc.isConnected) FarmaColors.GreenDeep else FarmaColors.Quiet
                            )
                        }
                        if (!active) Text("Switch", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FarmaColors.GreenDark)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        SoftButton("Add another account", onClick = onAddAccount, icon = Icons.Rounded.Add, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Text(
            "Starting a new farm or joining another team adds an account here. Switching accounts keeps each farm's records separate; nothing is deleted.",
            fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint
        )

        if (current != null && farm != null) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = FarmaColors.Line)
            Spacer(Modifier.height(14.dp))
            Text("Team · ${farm.name}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
            Spacer(Modifier.height(3.dp))
            Text("You are ${current.role}. ${if (store.isLead) "You can invite workers and change farm settings." else "Ask the farm lead for team changes."}", fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
            if (store.isLead) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("FARM CODE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Faint, letterSpacing = 0.6.sp)
                        Spacer(Modifier.height(3.dp))
                        Text(farm.code, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = FarmaColors.GreenDeep)
                    }
                    PresetChip("Copy code", onClick = { clipboard.setText(AnnotatedString(farm.code)) })
                }
                Spacer(Modifier.height(8.dp))
                if (current.isConnected) {
                    SoftButton("Invite a worker on WhatsApp", onClick = {
                        val invite = "Join our farm on Farma 🐖\n\nFarm: ${farm.name}\nFarm code: ${farm.code}\nServer: ${current.serverUrl}\n\nAsk me for your own Frappe API key and secret. Then open Farma → Join a team and enter these details. Once joined, the farm works offline on your phone."
                        ShareUtils.shareToWhatsApp(context, invite, "Join ${farm.name} on Farma")
                    }, modifier = Modifier.fillMaxWidth())
                } else {
                    InfoBanner("Connect this farm to Frappe in Settings before inviting workers. They need the server and their own API key.", tone = BannerTone.INFO)
                }
            }
            val members = store.members.filter { it.active }
            if (members.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                members.forEach { m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(m.displayName.ifBlank { m.user }, fontSize = 13.sp, color = FarmaColors.Ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(m.role, fontSize = 11.sp, color = FarmaColors.Quiet, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SoftButton("Open team & sync settings", onClick = onOpenSettings, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(8.dp))
    }
}
