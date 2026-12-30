package app.farma.android.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.farma.android.BuildConfig
import app.farma.android.FarmaStore
import app.farma.android.data.Roles
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers
import app.farma.android.notify.Reminders
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(store: FarmaStore, onBack: () -> Unit, onOpenAccount: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val account = store.activeAccount ?: return
    val farm = store.farm ?: return
    val canManage = store.isLead
    val scope = rememberCoroutineScope()

    // Farm lead settings
    var farmName by remember(farm.updatedAt) { mutableStateOf(farm.name) }
    var currency by remember(farm.updatedAt) { mutableStateOf(farm.currency) }
    var weightUnit by remember(farm.updatedAt) { mutableStateOf(farm.weightUnit) }
    var bagKgText by remember(farm.updatedAt) { mutableStateOf(Numbers.qty(farm.feedBagKg)) }
    var withdrawalText by remember(farm.updatedAt) { mutableStateOf(farm.defaultWithdrawalDays.toString()) }
    var farmMessage by remember { mutableStateOf("") }
    var farmError by remember { mutableStateOf("") }

    // Frappe connection
    var serverUrl by remember(account.id) { mutableStateOf(account.serverUrl) }
    var apiKey by remember(account.id) { mutableStateOf(account.apiKey) }
    var apiSecret by remember(account.id) { mutableStateOf("") }
    var editingConnection by remember { mutableStateOf(false) }
    var connectionError by remember { mutableStateOf("") }
    val connected = account.isConnected

    // Reminders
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

    var updateSource by remember { mutableStateOf(store.updateManifest()) }
    var updateSourceMessage by remember { mutableStateOf("") }

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 28.dp)
        ) {
            BackTitle("Settings", onBack)
            Spacer(Modifier.height(12.dp))

            // ---------------------------------------------------------------- Team
            SectionHeader("Team & accounts")
            Spacer(Modifier.height(8.dp))
            FarmaCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EmojiBadge("👤", size = 42.dp)
                    Column(Modifier.weight(1f)) {
                        Text(account.displayName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                        Text("${account.role} · ${farm.name}", fontSize = 12.sp, color = FarmaColors.Quiet)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Accounts & team", onClick = onOpenAccount, modifier = Modifier.weight(1f))
                }
                if (canManage) {
                    Spacer(Modifier.height(12.dp))
                    Text("FARM CODE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Faint, letterSpacing = 0.6.sp)
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FarmaCard(
                            onClick = { clipboard.setText(AnnotatedString(farm.code)); farmMessage = "Farm code copied." },
                            padding = 11.dp, containerColor = FarmaColors.GreenMist, border = null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(farm.code, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.5.sp, color = FarmaColors.GreenDeep)
                        }
                        SoftButton("Copy", onClick = { clipboard.setText(AnnotatedString(farm.code)); farmMessage = "Farm code copied." }, modifier = Modifier.width(80.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    if (connected) {
                        PrimaryButton("Invite a worker", onClick = {
                            val invite = "Join our farm on Farma 🐖\n\nFarm: ${farm.name}\nFarm code: ${farm.code}\nServer: ${account.serverUrl}\n\nAsk me for your own Frappe API key and secret (I create them for your user in Frappe). Then open Farma → Join a team and enter these details. Once joined, the farm works offline on your phone."
                            ShareUtils.shareToWhatsApp(context, invite, "Join ${farm.name} on Farma")
                        }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text("You share the code and server; each worker gets their own API key and secret from the farm lead. Never share your API secret in a public group.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
                    } else {
                        InfoBanner("Connect this farm to Frappe below before inviting workers. The farm is created on your server on first sync.", tone = BannerTone.INFO)
                    }
                }
                if (store.members.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("TEAM MEMBERS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Faint, letterSpacing = 0.6.sp)
                    Spacer(Modifier.height(5.dp))
                    store.members.filter { it.active }.forEach { m ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(m.displayName.ifBlank { m.user }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                                if (m.displayName != m.user) Text(m.user, fontSize = 11.sp, color = FarmaColors.Faint)
                            }
                            StatusBadge(m.role.uppercase(), if (m.role == Roles.OWNER) FarmaColors.GreenSoft else FarmaColors.Side, if (m.role == Roles.OWNER) FarmaColors.GreenDeep else FarmaColors.Quiet)
                        }
                    }
                    Text("Roles are changed by an administrator in Frappe Desk.", fontSize = 11.sp, color = FarmaColors.Faint)
                }
            }
            Spacer(Modifier.height(18.dp))

            // ---------------------------------------------------------------- Farm settings
            SectionHeader("Farm lead settings")
            Spacer(Modifier.height(3.dp))
            Text("Used on this phone and synced to your team's other devices.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            FarmaCard(padding = 14.dp) {
                if (!canManage) {
                    InfoBanner("Only the farm lead (Owner) or a Manager can change these settings. You can still view them.", tone = BannerTone.INFO)
                    Spacer(Modifier.height(10.dp))
                }
                FieldLabel("Farm name")
                FarmaTextField(farmName, { farmName = it; farmError = "" }, "Farm name", enabled = canManage)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        FieldLabel("Currency")
                        FarmaTextField(currency, { currency = it.uppercase().take(5); farmError = "" }, "ZMW", enabled = canManage)
                    }
                    Column(Modifier.weight(1f)) {
                        FieldLabel("Weight unit")
                        FarmaTextField(weightUnit, { weightUnit = it.take(6); farmError = "" }, "kg", enabled = canManage)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        FieldLabel("Feed bag size (kg)")
                        FarmaTextField(bagKgText, { bagKgText = it; farmError = "" }, "50", keyboardType = KeyboardType.Decimal, enabled = canManage)
                    }
                    Column(Modifier.weight(1f)) {
                        FieldLabel("Default withdrawal days")
                        FarmaTextField(withdrawalText, { withdrawalText = it; farmError = "" }, "0", keyboardType = KeyboardType.Number, enabled = canManage)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Default withdrawal applies when a medicine does not have its own days. It is a record-keeping prompt, not veterinary advice.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
                if (farmError.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(farmError, tone = BannerTone.ERROR) }
                if (farmMessage.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(farmMessage, tone = BannerTone.GOOD) }
                if (canManage) {
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Save farm settings", onClick = {
                        val bag = Numbers.parse(bagKgText)
                        val days = withdrawalText.trim().toIntOrNull()
                        when {
                            farmName.isBlank() -> { farmError = "Farm name cannot be empty."; farmMessage = "" }
                            bag == null || bag <= 0.0 -> { farmError = "Enter a feed bag size greater than zero (for example 50)."; farmMessage = "" }
                            days == null || days < 0 -> { farmError = "Default withdrawal days must be a whole number, zero or more."; farmMessage = "" }
                            else -> {
                                val result = store.saveFarmSettings(farmName, currency, weightUnit, bag, days)
                                if (result.isSuccess) { farmError = ""; farmMessage = "Farm settings saved." }
                                else { farmMessage = ""; farmError = result.exceptionOrNull()?.message ?: "Could not save farm settings." }
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(18.dp))

            // ---------------------------------------------------------------- Sync
            SectionHeader("Frappe sync")
            Spacer(Modifier.height(3.dp))
            Text("Works offline on this phone. Connecting lets your team share records and keeps a copy on your Frappe server.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            FarmaCard(padding = 14.dp) {
                if (connected && !editingConnection) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge("CONNECTED", FarmaColors.GreenSoft, FarmaColors.GreenDeep)
                        Text(Dates.timestamp(account.lastSyncAt).let { if (it == "never") "Not synced yet" else "Last sync $it" }, fontSize = 12.sp, color = FarmaColors.Quiet)
                    }
                    Spacer(Modifier.height(10.dp))
                    KeyValue("Server", account.serverUrl)
                    KeyValue("API key", account.apiKey.take(6) + "••••" + account.apiKey.takeLast(2))
                    KeyValue("Role on farm", account.role)
                    KeyValue("Pending offline records", "will upload on next sync")
                    if (store.syncing) {
                        Spacer(Modifier.height(8.dp))
                        Text("Syncing…", fontSize = 13.sp, color = FarmaColors.GreenDark, fontWeight = FontWeight.SemiBold)
                    }
                    if (store.syncMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(store.syncMessage, tone = messageTone(store.syncMessage))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(if (store.syncing) "Syncing…" else "Sync now", onClick = { store.syncNow() }, enabled = !store.syncing, modifier = Modifier.weight(1.2f))
                        SoftButton("Change connection", onClick = { editingConnection = true; connectionError = "" }, modifier = Modifier.weight(1f))
                    }
                } else {
                    if (connected) {
                        InfoBanner("Editing your connection. Leave the API secret blank to keep the saved one.", tone = BannerTone.INFO)
                        Spacer(Modifier.height(10.dp))
                    } else {
                        InfoBanner("First time connecting? Enter the Frappe server, your API key and secret. On first sync this farm is created on the server and you become its Owner.", tone = BannerTone.INFO)
                        Spacer(Modifier.height(10.dp))
                    }
                    FieldLabel("Frappe server address")
                    FarmaTextField(serverUrl, { serverUrl = it; connectionError = "" }, "https://farms.example.com", keyboardType = KeyboardType.Uri)
                    Spacer(Modifier.height(10.dp))
                    FieldLabel("API key")
                    FarmaTextField(apiKey, { apiKey = it; connectionError = "" }, "From your Frappe user profile")
                    Spacer(Modifier.height(10.dp))
                    FieldLabel("API secret")
                    FarmaTextField(apiSecret, { apiSecret = it; connectionError = "" }, if (connected) "Leave blank to keep the saved secret" else "From your Frappe user profile", password = true)
                    if (connectionError.isNotBlank()) { Spacer(Modifier.height(8.dp)); InfoBanner(connectionError, tone = BannerTone.ERROR) }
                    if (store.syncMessage.isNotBlank() && store.syncing) {
                        Spacer(Modifier.height(8.dp))
                        Text("Connecting & syncing…", fontSize = 13.sp, color = FarmaColors.GreenDark, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton(if (store.syncing) "Syncing…" else if (connected) "Save & sync" else "Connect & sync", enabled = !store.syncing, onClick = {
                            val cleanServer = serverUrl.trim()
                            val cleanKey = apiKey.trim()
                            val secret = apiSecret.trim().ifBlank { if (connected) account.apiSecret else "" }
                            when {
                                cleanServer.isBlank() -> connectionError = "Enter the Frappe server address."
                                cleanKey.isBlank() -> connectionError = "Enter your Frappe API key."
                                secret.isBlank() -> connectionError = "Enter your Frappe API secret."
                                else -> {
                                    connectionError = ""
                                    store.connectAndSync(cleanServer, cleanKey, secret)
                                    editingConnection = false
                                }
                            }
                        }, modifier = Modifier.weight(1.4f))
                        if (connected) {
                            SoftButton("Cancel", onClick = { editingConnection = false; serverUrl = account.serverUrl; apiKey = account.apiKey; apiSecret = ""; connectionError = "" }, modifier = Modifier.weight(1f))
                        }
                    }
                    if (store.syncMessage.isNotBlank() && !store.syncing && !connected) {
                        Spacer(Modifier.height(8.dp))
                        InfoBanner(store.syncMessage, tone = messageTone(store.syncMessage))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Use HTTPS in production. Keep your API secret private. Standalone farms never need to connect.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
                }
            }
            if (connected && store.syncMessage.isNotBlank() && !editingConnection) {
                // Message is shown inside the connected card above; no duplicate.
            }
            Spacer(Modifier.height(18.dp))

            // ---------------------------------------------------------------- Reminders
            SectionHeader("Reminders")
            Spacer(Modifier.height(8.dp))
            FarmaCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EmojiBadge("🔔", size = 42.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Morning reminder", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                        Text("One quiet summary around 08:00 for low stock, due activities, follow-ups and withdrawals.", fontSize = 12.sp, lineHeight = 16.sp, color = FarmaColors.Quiet)
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                    SoftButton("Turn on reminders", onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth())
                } else if (notifGranted) {
                    StatusBadge("REMINDERS ON", FarmaColors.GreenSoft, FarmaColors.GreenDeep)
                } else {
                    InfoBanner("Allow notifications for Farma in Android settings to receive reminders.", tone = BannerTone.INFO)
                }
            }
            Spacer(Modifier.height(18.dp))

            // ---------------------------------------------------------------- Updates & about
            SectionHeader("App & updates")
            Spacer(Modifier.height(8.dp))
            FarmaCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EmojiBadge("🌱", size = 42.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Farma ${BuildConfig.VERSION_NAME.removeSuffix("-test")}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                        Text("Free and open source under GPL-3.0. Built offline first.", fontSize = 12.sp, color = FarmaColors.Quiet)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(if (store.checkingUpdate) "Checking…" else "Check for updates", enabled = !store.checkingUpdate, onClick = { store.checkForUpdates(true) }, modifier = Modifier.weight(1.3f))
                    SoftButton("Switch account", onClick = onOpenAccount, modifier = Modifier.weight(1f))
                }
                if (store.updateCheckMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(store.updateCheckMessage, tone = if (store.updateCheckMessage.startsWith("Update available")) BannerTone.GOOD else BannerTone.INFO)
                }
                Spacer(Modifier.height(10.dp))
                FieldLabel("Custom update source (advanced)")
                FarmaTextField(updateSource, { updateSource = it; updateSourceMessage = "" }, "https://your-site.example/update.json")
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Save update source", onClick = { store.setUpdateManifest(updateSource); updateSourceMessage = "Update source saved." }, modifier = Modifier.weight(1f))
                    if (updateSource.isNotBlank()) PresetChip("Clear", onClick = { updateSource = ""; store.setUpdateManifest(""); updateSourceMessage = "Using server and built-in update sources." })
                }
                if (updateSourceMessage.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(updateSourceMessage, fontSize = 12.sp, color = FarmaColors.Quiet)
                }
                Spacer(Modifier.height(6.dp))
                Text("Updates are checked against your connected server and the built-in release feed. Files are only installed after Android confirms the download is signed by the same Farma key.", fontSize = 11.sp, lineHeight = 15.sp, color = FarmaColors.Faint)
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Farma · GPL-3.0 · Records stay on this phone until you connect and sync. Best-practice reminders do not replace veterinary advice.",
                fontSize = 11.sp, lineHeight = 16.sp, color = FarmaColors.Faint
            )
        }
    }
}

private fun messageTone(message: String): BannerTone {
    val lower = message.lowercase()
    return when {
        lower.contains("fail") || lower.contains("could not") || lower.contains("couldn't") || lower.contains("denied") ||
            lower.contains("not saved") || lower.contains("error") || lower.contains("unable") || lower.contains("check the") -> BannerTone.ERROR
        lower.contains("synced") || lower.contains("joined") || lower.contains("connected") || lower.contains("complete") -> BannerTone.GOOD
        else -> BannerTone.INFO
    }
}

@Composable
private fun KeyValue(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Text(key, fontSize = 12.sp, color = FarmaColors.Quiet, modifier = Modifier.width(118.dp))
        Text(value, fontSize = 12.sp, color = FarmaColors.Ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    }
}
