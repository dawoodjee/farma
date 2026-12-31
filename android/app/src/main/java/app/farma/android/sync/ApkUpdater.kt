package app.farma.android.sync

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class UpdateException(message: String) : Exception(message)

/**
 * Downloads a newer Farma APK, checks that it is signed with the same key as the installed
 * app, and hands it to Android's package installer. Android still asks the user to confirm.
 * (Kept from v0.1; independent of the sync protocol.)
 */
object ApkUpdater {
    suspend fun downloadAndVerify(
        context: Context, apkUrl: String, onProgress: suspend (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val url = try { URL(apkUrl) } catch (_: Exception) { throw UpdateException("The update link is not valid.") }
        if (url.protocol != "https" && url.protocol != "http") throw UpdateException("The update link is not valid.")
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val dest = File(dir, "farma-update.apk")
        val tmp = File(dir, "farma-update.apk.part")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 45_000
            setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
            setRequestProperty("User-Agent", "Farma-Android-Updater")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                if (code == 404) throw UpdateException("No update file was found at that link yet.")
                throw UpdateException("The update download failed (HTTP $code).")
            }
            val total = conn.contentLengthLong
            var received = 0L
            var lastPercent = -1
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        received += read
                        if (total > 0) {
                            val percent = ((received * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent / 100f)
                            }
                        }
                    }
                }
            }
            if (received == 0L) throw UpdateException("The update file was empty.")
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            onProgress(1f)
        } catch (e: UpdateException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw UpdateException("Could not download the update. Check your connection and try again.")
        } finally {
            conn.disconnect()
        }
        if (!hasSameSigner(context, dest.absolutePath)) {
            dest.delete()
            throw UpdateException("That update is not signed by the same Farma key, so it was not installed. Download Farma only from the official release page.")
        }
        dest
    }

    private fun signerDigests(context: Context, apkPath: String?): List<String> {
        return try {
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            @Suppress("DEPRECATION")
            val info = if (apkPath == null) {
                context.packageManager.getPackageInfo(context.packageName, flags)
            } else {
                context.packageManager.getPackageArchiveInfo(apkPath, flags)
            }
            val signing = info?.signingInfo ?: return emptyList()
            val signatures = if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
            signatures?.map { sig ->
                MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun hasSameSigner(context: Context, apkPath: String): Boolean {
        val installed = signerDigests(context, null)
        val candidate = signerDigests(context, apkPath)
        return installed.isNotEmpty() && candidate.isNotEmpty() && installed.any { it in candidate }
    }

    fun canInstallPackages(context: Context): Boolean =
        try { context.packageManager.canRequestPackageInstalls() } catch (_: Exception) { true }

    fun openInstallPermission(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            // Some OEMs do not expose this screen; the install attempt below will explain.
        }
    }

    fun install(context: Context, apkFile: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openReleasePage(context: Context, releaseUrl: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
