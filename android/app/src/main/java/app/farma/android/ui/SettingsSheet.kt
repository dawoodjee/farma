package app.farma.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.AppState
import app.farma.android.BuildConfig
import app.farma.android.FarmaStore
import app.farma.android.domain.Invite
import app.farma.android.domain.SyncStatus
import app.farma.android.sync.FarmaUrls

/**
 * Settings sheet: farm name + your name, farm key (copy / share invite + security note),
 * sync status with pending count / last sync / Sync now, optional self-hosted server URL
 * (hosted Farma is the default), update check (+ optional custom manifest), about/GPL-3.0,
 * and the guarded "Start over".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(store: FarmaStore, state: AppState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val profile = state.profile ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hosted = FarmaUrls.normalize(BuildConfig.HOSTED_BASE_URL)
    val versionLabel = BuildConfig.VERSION_NAME.removeSuffix("-test")

    // Farm details: local edits, applied only by "Save details".
    var farmName by rememberSaveable(profile.farmKey) { mutableStateOf(profile.farmName) }
    var yourName by rememberSaveable(profile.farmKey) { mutableStateOf(profile.reporterName) }
    var detailsError by remember { mutableStateOf<String?>(null) }
    var detailsSaved by remember { mutableStateOf(false) }

    // Server override.
    var serverInput by rememberSaveable(profile.farmKey) { mutableStateOf(profile.serverUrl) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var serverMessage by remember { mutableStateOf<String?>(null) }

    // Advanced update source.
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var manifestInput by rememberSaveable { mutableStateOf(store.updateManifestUrl()) }
    var manifestError by remember { mutableStateOf<String?>(null) }
    var manifestSaved by remember { mutableStateOf(false) }

    var confirmStartOver by remember { mutableStateOf(false) }

    val pillKind = state.pillKind()
    val (_, pillForeground) = pillPalette(pillKind)
    val pending = state.pendingCount
    val lastAttemptKind = profile.lastAttemptKind

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = FarmaColors.Page,
        dragHandle = { BottomSheetDefaults.DragHandle(color = FarmaColors.Line) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Settings",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = FarmaColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = FarmaColors.Quiet)
                }
            }
            Spacer(Modifier.height(4.dp))

            // ---- FARM -----------------------------------------------------------------
            SectionLabel("FARM")
            SettingsCard {
                OutlinedTextField(
                    value = farmName,
                    onValueChange = {
                        if (it.length <= 80) farmName = it
                        detailsError = null
                        detailsSaved = false
                    },
                    label = { Text("Farm name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    isError = detailsError != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = yourName,
                    onValueChange = {
                        if (it.length <= 80) yourName = it
                        detailsError = null
                        detailsSaved = false
                    },
                    label = { Text("Your name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    supportingText = {
                        Text("Shown as the reporter on today's report. New days use these names.", fontSize = 11.sp)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                detailsError?.let { message ->
                    Spacer(Modifier.height(2.dp))
                    Text(message, fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Red)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (detailsSaved) {
                        Text("Saved", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.GreenDark)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            val err = store.saveProfileDetails(farmName, yourName)
                            detailsError = err
                            detailsSaved = err == null
                            if (err == null) store.toast("Farm details saved")
                        },
                        enabled = farmName != profile.farmName || yourName != profile.reporterName,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FarmaColors.Green,
                            contentColor = Color.White,
                            disabledContainerColor = FarmaColors.Card,
                            disabledContentColor = FarmaColors.Faint,
                        ),
                    ) {
                        Text("Save details", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // ---- FARM KEY -------------------------------------------------------------
            SectionLabel("FARM KEY")
            SettingsCard {
                Text(
                    text = profile.farmKey,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    color = FarmaColors.Ink,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (ShareUtils.copyText(context, "Farma farm key", profile.farmKey)) {
                                store.toast("Farm key copied")
                            } else {
                                store.toast("Could not copy the key.")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(1.dp, FarmaColors.Line),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = FarmaColors.Surface,
                            contentColor = FarmaColors.GreenDark,
                        ),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy key", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            if (!ShareUtils.shareText(context, Invite.text(profile.farmKey), "Join our Farma daily report")) {
                                store.toast("No app is available to share the invite.")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(1.dp, FarmaColors.Line),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = FarmaColors.Surface,
                            contentColor = FarmaColors.Ink,
                        ),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share invite", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = FarmaColors.Amber,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Anyone with this key can view and edit your farm's reports. Share it only with your team. There is no account or password — the key is the access.",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = FarmaColors.Quiet,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            // ---- SYNC -----------------------------------------------------------------
            SectionLabel("SYNC")
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(pillForeground)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = state.pillLabel(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = pillForeground,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                InfoRow("Pending", SyncStatus.reports(pending))
                InfoRow("Last sync", formatLastSync(profile.lastSyncMs))
                if (lastAttemptKind == "error" && profile.lastAttemptMessage.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = profile.lastAttemptMessage,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = FarmaColors.Red,
                    )
                }
                if (lastAttemptKind == "offline") {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "You're offline. Reports stay on this phone and sync when a connection is available.",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = FarmaColors.Amber,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { store.syncNow() },
                    enabled = !state.syncing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FarmaColors.GreenMist,
                        contentColor = FarmaColors.GreenDeep,
                        disabledContainerColor = FarmaColors.Card,
                        disabledContentColor = FarmaColors.Faint,
                    ),
                ) {
                    if (state.syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            color = FarmaColors.GreenDark,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Syncing…", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync now", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // ---- SERVER ---------------------------------------------------------------
            SectionLabel("SERVER")
            SettingsCard {
                Text(
                    text = "Farma is hosted at $hosted. Leave this as is unless you run your own Farma server.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = FarmaColors.Quiet,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = serverInput,
                    onValueChange = {
                        serverInput = it
                        serverError = null
                        serverMessage = null
                    },
                    label = { Text("Server URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    isError = serverError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = {
                        Text(
                            "Default: hosted Farma at $hosted. Changing servers sends this phone's reports to the new server.",
                            fontSize = 11.sp,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                serverError?.let { message ->
                    Spacer(Modifier.height(2.dp))
                    Text(message, fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Red)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    serverMessage?.let { message ->
                        Text(
                            text = message,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = FarmaColors.GreenDark,
                            modifier = Modifier.weight(1f),
                        )
                    } ?: Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            val err = store.changeServer(serverInput)
                            serverError = err
                            if (err == null) {
                                serverInput = store.state.profile?.serverUrl ?: serverInput
                                serverMessage = "Server saved — syncing your reports there."
                            } else {
                                serverMessage = null
                            }
                        },
                        enabled = serverInput.trim() != profile.serverUrl,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FarmaColors.Green,
                            contentColor = Color.White,
                            disabledContainerColor = FarmaColors.Card,
                            disabledContentColor = FarmaColors.Faint,
                        ),
                    ) {
                        Text("Save server", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // ---- UPDATES --------------------------------------------------------------
            SectionLabel("UPDATES")
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Farma $versionLabel", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                        Text("Version code ${BuildConfig.VERSION_CODE}", fontSize = 11.5.sp, color = FarmaColors.Quiet)
                    }
                    OutlinedButton(
                        onClick = { store.checkForUpdates() },
                        enabled = !state.updateChecking,
                        modifier = Modifier.height(42.dp),
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(1.dp, FarmaColors.Line),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = FarmaColors.Surface,
                            contentColor = FarmaColors.Ink,
                            disabledContainerColor = FarmaColors.Card,
                            disabledContentColor = FarmaColors.Faint,
                        ),
                    ) {
                        if (state.updateChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = FarmaColors.GreenDark,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Checking…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("Check for updates", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                state.updateMessage?.let { message ->
                    Spacer(Modifier.height(6.dp))
                    Text(message, fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Quiet)
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (showAdvanced) "Hide advanced update source" else "Advanced update source",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FarmaColors.GreenDark,
                    )
                }
                if (showAdvanced) {
                    OutlinedTextField(
                        value = manifestInput,
                        onValueChange = {
                            manifestInput = it
                            manifestError = null
                            manifestSaved = false
                        },
                        label = { Text("Custom update.json URL (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = farmFieldColors(),
                        isError = manifestError != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        supportingText = {
                            Text(
                                "Leave blank to use the built-in releases from github.com/dawoodjee/farma. Updates must be signed with the same Farma key to install.",
                                fontSize = 11.sp,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    manifestError?.let { message ->
                        Spacer(Modifier.height(2.dp))
                        Text(message, fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Red)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (manifestSaved) {
                            Text("Saved", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.GreenDark)
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = {
                                val err = store.saveUpdateManifest(manifestInput)
                                manifestError = err
                                manifestSaved = err == null
                                if (err == null) {
                                    manifestInput = store.updateManifestUrl()
                                    store.toast("Update source saved")
                                }
                            },
                            modifier = Modifier.height(42.dp),
                            shape = RoundedCornerShape(13.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FarmaColors.Green,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text("Save manifest", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // ---- ABOUT ----------------------------------------------------------------
            SectionLabel("ABOUT")
            SettingsCard {
                Text("Farma $versionLabel", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "A minimal one-page daily report for livestock and feed, synced with your team.",
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = FarmaColors.Quiet,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Free and open-source software under the GNU General Public License v3.0 (GPL-3.0). Source: github.com/dawoodjee/farma",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = FarmaColors.Quiet,
                )
            }

            Spacer(Modifier.height(20.dp))

            // ---- START OVER (guarded) -------------------------------------------------
            OutlinedButton(
                onClick = { confirmStartOver = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FarmaColors.Red.copy(alpha = 0.35f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = FarmaColors.Surface,
                    contentColor = FarmaColors.Red,
                ),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text("Start over", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Clears this phone's farm profile and reports so you can start or join another farm. Your farm on the server is not deleted.",
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = FarmaColors.Faint,
            )

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FarmaColors.Green, contentColor = Color.White),
            ) {
                Text("Done", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (confirmStartOver) {
        AlertDialog(
            onDismissRequest = { confirmStartOver = false },
            containerColor = FarmaColors.Page,
            shape = RoundedCornerShape(26.dp),
            title = {
                Text("Start over?", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
            },
            text = {
                Column {
                    Text(
                        text = "This clears the farm profile and all reports saved on this phone. Reports already on the server are not deleted — keep your farm key if you want to rejoin.",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = FarmaColors.Ink,
                    )
                    if (pending > 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "${SyncStatus.reports(pending)} on this phone ${if (pending == 1) "has" else "have"} not synced yet and will be lost.",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FarmaColors.Red,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("This cannot be undone.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Quiet)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmStartOver = false
                        store.startOver()
                        onDismiss()
                    }
                ) {
                    Text("Start over", color = FarmaColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmStartOver = false }) {
                    Text("Cancel", color = FarmaColors.Quiet)
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(FarmaColors.Surface)
            .border(1.dp, FarmaColors.Line, RoundedCornerShape(18.dp))
            .padding(14.dp),
        content = content,
    )
}
