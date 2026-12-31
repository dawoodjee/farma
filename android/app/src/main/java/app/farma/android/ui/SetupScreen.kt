package app.farma.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.AppState
import app.farma.android.BuildConfig
import app.farma.android.FarmaStore
import app.farma.android.sync.FarmaUrls

/**
 * First-run overlay. Two clear paths:
 *  - Start a new farm: farm name + your name -> farm key generated on the phone, today's
 *    report seeded and saved dirty, sync starts immediately (works offline; the first save
 *    provisions the farm on the hosted server so teammates can join).
 *  - Join with a farm key: key + your name -> daily_report_pull; joins only when found, with
 *    clear messages for an invalid key, a key the server does not know, and no network.
 *
 * The server row defaults to hosted Farma at BuildConfig.HOSTED_BASE_URL and discloses it
 * in join mode; it can be changed for a self-hosted server (also available in Settings).
 */
@Composable
fun SetupScreen(store: FarmaStore, state: AppState) {
    val hosted = FarmaUrls.normalize(BuildConfig.HOSTED_BASE_URL)
    var joinMode by rememberSaveable { mutableStateOf(false) }
    var farmName by rememberSaveable { mutableStateOf("") }
    var yourName by rememberSaveable { mutableStateOf("") }
    var farmKey by rememberSaveable { mutableStateOf("") }
    var showServer by rememberSaveable { mutableStateOf(false) }
    var serverUrl by rememberSaveable { mutableStateOf(hosted) }

    val busy = state.setupBusy
    val effectiveServer = FarmaUrls.normalize(if (showServer) serverUrl else hosted).ifEmpty { hosted }
    val serverPhrase = if (effectiveServer == hosted) {
        "Farma's hosted server at $hosted"
    } else {
        "the self-hosted server at $effectiveServer"
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(FarmaColors.Page)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(30.dp))
        Wordmark(fontSize = 34)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "One page. One report. Synced with your team.",
            fontSize = 15.sp,
            lineHeight = 21.sp,
            color = FarmaColors.Quiet,
        )
        Spacer(Modifier.height(22.dp))

        // ---- mode switch --------------------------------------------------------------
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(FarmaColors.Card)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ModeTab(
                label = "Start a new farm",
                selected = !joinMode,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    joinMode = false
                    store.clearSetupError()
                },
            )
            ModeTab(
                label = "Join with a farm key",
                selected = joinMode,
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    joinMode = true
                    store.clearSetupError()
                },
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- form card ----------------------------------------------------------------
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(FarmaColors.Surface)
                .border(1.dp, FarmaColors.Line, RoundedCornerShape(22.dp))
                .padding(16.dp)
        ) {
            if (!joinMode) {
                OutlinedTextField(
                    value = farmName,
                    onValueChange = {
                        if (it.length <= 80) farmName = it
                        store.clearSetupError()
                    },
                    label = { Text("Farm name") },
                    placeholder = { Text("e.g. Mwamba Piggery") },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = yourName,
                    onValueChange = {
                        if (it.length <= 80) yourName = it
                        store.clearSetupError()
                    },
                    label = { Text("Your name") },
                    placeholder = { Text("e.g. Chanda") },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    supportingText = { Text("Shown on the report. Optional.", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "We'll generate a farm key for your team and save today's report. Works offline; it syncs as soon as you're connected.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = FarmaColors.Quiet,
                )
            } else {
                OutlinedTextField(
                    value = farmKey,
                    onValueChange = {
                        farmKey = it.uppercase().take(22)
                        store.clearSetupError()
                    },
                    label = { Text("Farm key") },
                    placeholder = { Text("FRM-XXXX-XXXX-XXXX") },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    supportingText = { Text("Ask your farm lead for the 18-character key.", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = yourName,
                    onValueChange = {
                        if (it.length <= 80) yourName = it
                        store.clearSetupError()
                    },
                    label = { Text("Your name") },
                    placeholder = { Text("e.g. Chanda") },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    supportingText = { Text("Shown on the report. Optional.", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Joining uses $serverPhrase. You'll get that farm's reports from there.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = FarmaColors.Quiet,
                )
            }

            Spacer(Modifier.height(8.dp))

            // ---- server disclosure + optional override ---------------------------------
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Sync server",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FarmaColors.Quiet,
                    )
                    Text(
                        text = if (effectiveServer == hosted) "Hosted Farma · $hosted" else effectiveServer,
                        fontSize = 12.sp,
                        color = FarmaColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = {
                        showServer = !showServer
                        if (!showServer) serverUrl = hosted
                        store.clearSetupError()
                    },
                    enabled = !busy,
                ) {
                    Text(
                        text = if (showServer) "Use hosted" else "Change",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = FarmaColors.GreenDark,
                    )
                }
            }
            if (showServer) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = {
                        serverUrl = it
                        store.clearSetupError()
                    },
                    label = { Text("Server URL") },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = {
                        Text("Default: hosted Farma at $hosted. Change only for your own Farma server.", fontSize = 11.sp)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // ---- error banner ----------------------------------------------------------
            state.setupError?.let { message ->
                Spacer(Modifier.height(10.dp))
                ErrorListBanner(title = "Couldn't continue", errors = listOf(message))
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val server = if (showServer) serverUrl else hosted
                    if (joinMode) store.joinFarm(farmKey, yourName, server) else store.startNewFarm(farmName, yourName, server)
                },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FarmaColors.Green,
                    contentColor = Color.White,
                    disabledContainerColor = FarmaColors.GreenSoft,
                    disabledContentColor = FarmaColors.GreenDark,
                ),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Joining…", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text(
                        text = if (joinMode) "Join farm" else "Start a new farm",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Anyone with your farm key can view and edit your farm's reports. Share it only with your team. There is no account, email or password — the key is the access.",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = FarmaColors.Quiet,
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = "Farma ${BuildConfig.VERSION_NAME.removeSuffix("-test")} · GPL-3.0 · No account or email needed",
            fontSize = 11.sp,
            color = FarmaColors.Faint,
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
    }
}
