package app.farma.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.BuildConfig
import app.farma.android.sync.ApkUpdater
import app.farma.android.sync.UpdateException
import app.farma.android.sync.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Built-in updater: check -> download -> verify signer -> Android installer. No browser
 * or loose scripts are required for the normal update path.
 */
@Composable
fun UpdateDialog(info: UpdateInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var message by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = FarmaColors.Page,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
        title = {
            Column {
                Text("Update available", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
                Spacer(Modifier.height(3.dp))
                Text("Farma ${info.versionName}", fontSize = 14.sp, color = FarmaColors.GreenDark, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column {
                Text(
                    info.notes.ifBlank { "A newer version of Farma is ready." },
                    fontSize = 14.sp, lineHeight = 20.sp, color = FarmaColors.Ink
                )
                Spacer(Modifier.height(12.dp))
                if (busy) {
                    LinearProgressIndicator(
                        progress = { progress }, color = FarmaColors.Green, trackColor = FarmaColors.GreenSoft,
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Downloading ${(progress * 100).toInt()}% — keep Farma open for a moment.", fontSize = 12.sp, color = FarmaColors.Quiet)
                }
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(message, tone = if (message.contains("ready") || message.contains("installing", true) || message.contains("Allow", true)) BannerTone.INFO else BannerTone.ERROR)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Farma checks that the download is signed by the same key as this app before Android installs it. Your records stay on this phone.",
                    fontSize = 11.sp, lineHeight = 16.sp, color = FarmaColors.Faint
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                if (!ApkUpdater.canInstallPackages(context)) {
                    ApkUpdater.openInstallPermission(context)
                    message = "Allow Farma to install apps in the screen that just opened, then come back and tap Update now again."
                    return@TextButton
                }
                if (info.apkUrl.isBlank()) {
                    ApkUpdater.openReleasePage(context, info.releaseUrl.ifBlank { BuildConfig.DEFAULT_UPDATE_PAGE })
                    return@TextButton
                }
                busy = true
                progress = 0f
                message = ""
                scope.launch {
                    try {
                        val file = ApkUpdater.downloadAndVerify(context, info.apkUrl) { p ->
                            withContext(Dispatchers.Main) { progress = p }
                        }
                        busy = false
                        progress = 1f
                        val opened = ApkUpdater.install(context, file)
                        if (opened) message = "Android is installing Farma ${info.versionName}. Follow the prompt on screen, then reopen Farma."
                        else message = "The download is ready, but Android could not open the installer. Tap Open release page to finish installing."
                    } catch (e: UpdateException) {
                        busy = false
                        message = e.message ?: "The update could not be installed."
                    } catch (e: Exception) {
                        busy = false
                        message = e.message ?: "The update could not be installed."
                    }
                }
            }) {
                Text(
                    if (busy) "Downloading…" else if (progress >= 1f && message.startsWith("Android")) "Installing…" else "Update now",
                    color = FarmaColors.GreenDark, fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                ApkUpdater.openReleasePage(context, info.releaseUrl.ifBlank { BuildConfig.DEFAULT_UPDATE_PAGE })
            }) { Text("Open release page", color = FarmaColors.Quiet) }
        }
    )
}
