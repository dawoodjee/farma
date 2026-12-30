package app.farma.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.BuildConfig
import app.farma.android.FarmaStore
import app.farma.android.domain.Numbers
import kotlinx.coroutines.launch

private enum class OnboardMode { WELCOME, START, JOIN }

@Composable
fun OnboardingScreen(store: FarmaStore, canCancel: Boolean, onCancel: () -> Unit, onFinished: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(OnboardMode.WELCOME) }
    Box(Modifier.fillMaxSize().background(FarmaColors.Page)) {
        when (mode) {
            OnboardMode.WELCOME -> WelcomeStep(
                store = store, canCancel = canCancel, onCancel = onCancel,
                onStart = { mode = OnboardMode.START }, onJoin = { mode = OnboardMode.JOIN },
                onFinished = onFinished
            )
            OnboardMode.START -> StartFarmStep(store, onBack = { mode = OnboardMode.WELCOME }, onFinished = onFinished)
            OnboardMode.JOIN -> JoinTeamStep(store, onBack = { mode = OnboardMode.WELCOME }, onFinished = onFinished)
        }
    }
}

@Composable
private fun WelcomeStep(
    store: FarmaStore, canCancel: Boolean, onCancel: () -> Unit,
    onStart: () -> Unit, onJoin: () -> Unit, onFinished: () -> Unit
) {
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            FarmaWordmark()
            if (canCancel) {
                PresetChip("← Back to my farm", onClick = onCancel)
            } else {
                Text("v${BuildConfig.VERSION_NAME.removeSuffix("-test")}", style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(34.dp))
        Text("Your farm,\nin your pocket.", style = MaterialTheme.typography.displayLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            "Record animals, feed and treatments in a few taps — even with no network.",
            style = MaterialTheme.typography.bodyLarge, color = FarmaColors.Quiet
        )
        Spacer(Modifier.height(24.dp))

        // Warm, farm-coloured hero card using only local text and emoji (works offline).
        Box(
            Modifier.fillMaxWidth().height(194.dp).clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF14532D), Color(0xFF16A34A))))
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("Today on the farm", color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("649", color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
                    Spacer(Modifier.width(8.dp))
                    Text("pigs", color = Color.White.copy(alpha = 0.9f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    HeroMiniTag("🌾 Feed")
                    HeroMiniTag("💊 Health")
                    HeroMiniTag("📅 Tasks")
                }
            }
            Text("🐖", fontSize = 88.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 2.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BenefitCard("📴", "Offline first", "No signal? No problem.", Modifier.weight(1f))
            BenefitCard("👆", "Big taps", "Few words, clear icons.", Modifier.weight(1f))
            BenefitCard("📤", "Share daily", "Send the day on WhatsApp.", Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton(if (busy) "Preparing sample farm…" else "Start a farm", onClick = onStart, enabled = !busy)
        Spacer(Modifier.height(10.dp))
        SoftButton("Join a team", onClick = onJoin, icon = Icons.Rounded.Group, enabled = !busy)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PresetChip(
                "✨ Try the sample farm", onClick = {
                    if (!busy) {
                        busy = true
                        error = ""
                        val result = store.startDemo()
                        busy = false
                        if (result.isSuccess) onFinished() else error = result.exceptionOrNull()?.message ?: "Could not create the sample farm"
                    }
                }, enabled = !busy
            )
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(10.dp)); InfoBanner(error, tone = BannerTone.ERROR)
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "No account needed to start. Works offline; connect to Frappe when you are ready. Free and open source (GPL-3.0).",
            fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HeroMiniTag(text: String) {
    Box(Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 5.dp)) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BenefitCard(emoji: String, title: String, body: String, modifier: Modifier = Modifier) {
    FarmaCard(modifier = modifier, padding = 11.dp, shape = RoundedCornerShape(18.dp), containerColor = FarmaColors.Surface) {
        Text(emoji, fontSize = 22.sp)
        Spacer(Modifier.height(5.dp))
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink, lineHeight = 16.sp)
        Spacer(Modifier.height(2.dp))
        Text(body, fontSize = 11.sp, lineHeight = 14.sp, color = FarmaColors.Quiet)
    }
}

@Composable
private fun StartFarmStep(store: FarmaStore, onBack: () -> Unit, onFinished: () -> Unit) {
    var ownerName by rememberSaveable { mutableStateOf("") }
    var farmName by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf("ZMW") }
    var error by remember { mutableStateOf("") }
    val currencies = listOf("ZMW", "USD", "ZAR", "KES", "UGX", "NGN", "TZS")
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        BackTitle("Start a farm", onBack)
        Spacer(Modifier.height(18.dp))
        Text("A farm name and your name are enough. You can add everything else as you go.", style = MaterialTheme.typography.bodyLarge, color = FarmaColors.Quiet)
        Spacer(Modifier.height(18.dp))
        FieldLabel("Your name")
        FarmaTextField(ownerName, { ownerName = it; error = "" }, "e.g. Chanda", leading = "👤")
        Spacer(Modifier.height(14.dp))
        FieldLabel("Farm name")
        FarmaTextField(farmName, { farmName = it; error = "" }, "e.g. Mwamba Piggery", leading = "🏡")
        Spacer(Modifier.height(14.dp))
        FieldLabel("Currency")
        ChoiceChips(currencies, currency, { currency = it })
        Spacer(Modifier.height(16.dp))
        InfoBanner("This farm lives on this phone first. Add a Frappe server later in Settings to sync and invite your team. You can switch accounts any time.", tone = BannerTone.GOOD)
        if (error.isNotBlank()) { Spacer(Modifier.height(10.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Create farm", onClick = {
            if (farmName.isBlank()) { error = "Give your farm a name so the team knows which farm this is."; return@PrimaryButton }
            if (ownerName.isBlank()) { error = "Add your name so your team knows who recorded what."; return@PrimaryButton }
            val result = store.startFarm(ownerName, farmName, ownerName, currency)
            if (result.isSuccess) onFinished() else error = result.exceptionOrNull()?.message ?: "Could not create the farm. Try again."
        })
        Spacer(Modifier.height(10.dp))
        Text("Tip: no account, email or phone number is needed for a local farm.", fontSize = 12.sp, color = FarmaColors.Faint)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun JoinTeamStep(store: FarmaStore, onBack: () -> Unit, onFinished: () -> Unit) {
    var displayName by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var apiKey by rememberSaveable { mutableStateOf("") }
    var apiSecret by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val syncing = store.syncing
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        BackTitle("Join a team", onBack)
        Spacer(Modifier.height(18.dp))
        Text("Your farm lead shares four things with you: the farm code, the Frappe server, and your own API key and secret.", style = MaterialTheme.typography.bodyLarge, color = FarmaColors.Quiet)
        Spacer(Modifier.height(18.dp))
        FieldLabel("Your name")
        FarmaTextField(displayName, { displayName = it; error = "" }, "e.g. Mutale", leading = "👤", enabled = !syncing)
        Spacer(Modifier.height(14.dp))
        FieldLabel("Farm code")
        FarmaTextField(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '-' }.take(12); error = "" }, "8-character code", leading = "🔑", enabled = !syncing)
        Spacer(Modifier.height(14.dp))
        FieldLabel("Frappe server")
        FarmaTextField(serverUrl, { serverUrl = it; error = "" }, "https://farms.example.com", leading = "🌐", keyboardType = KeyboardType.Uri, enabled = !syncing)
        Spacer(Modifier.height(14.dp))
        FieldLabel("API key")
        FarmaTextField(apiKey, { apiKey = it; error = "" }, "From your Frappe user profile", leading = "🪪", enabled = !syncing)
        Spacer(Modifier.height(14.dp))
        FieldLabel("API secret")
        FarmaTextField(apiSecret, { apiSecret = it; error = "" }, "From your Frappe user profile", leading = "🔒", password = true, enabled = !syncing)
        Spacer(Modifier.height(14.dp))
        InfoBanner("You will join as a Worker. The farm lead can change your role in Frappe. After the first sync, this farm works offline like any other.", tone = BannerTone.GOOD)
        if (error.isNotBlank()) { Spacer(Modifier.height(10.dp)); InfoBanner(error, tone = BannerTone.ERROR) }
        Spacer(Modifier.height(18.dp))
        if (syncing) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                CircularProgressIndicator(color = FarmaColors.Green, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(9.dp))
                Text(store.syncMessage.ifBlank { "Joining the farm…" }, style = MaterialTheme.typography.bodyMedium)
            }
        }
        PrimaryButton(if (syncing) "Joining & syncing…" else "Join & sync", enabled = !syncing, onClick = {
            if (code.isBlank()) { error = "Enter the farm code from your farm lead."; return@PrimaryButton }
            if (serverUrl.isBlank()) { error = "Enter the Frappe server address."; return@PrimaryButton }
            if (apiKey.isBlank() || apiSecret.isBlank()) { error = "Enter your Frappe API key and API secret."; return@PrimaryButton }
            error = ""
            scope.launch {
                val result = store.joinFarm(displayName, serverUrl, apiKey, apiSecret, code)
                if (result.isSuccess) onFinished() else error = result.exceptionOrNull()?.message ?: "Could not join the farm."
            }
        })
        Spacer(Modifier.height(10.dp))
        Text("The API key and secret are created for your own Frappe user. Ask your farm lead for help if you do not have them yet.", fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint)
        Spacer(Modifier.height(16.dp))
    }
}
