package app.farma.android.sync

import app.farma.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int?,
    val apkUrl: String,
    val releaseUrl: String,
    val notes: String,
)

data class UpdateCheck(val update: UpdateInfo?, val message: String)

/**
 * Update sources, in order (first newer version wins):
 *
 *  1. an optional custom `update.json` manifest URL (Settings -> advanced),
 *  2. the connected Farma server's guest `farma.api.ping` (hosted by default; self-hosters
 *     can point it at their own update.json / APK),
 *  3. the built-in GitHub release manifest for `dawoodjee/farma`
 *     (`releases/latest/download/update.json`, APK `farma-android.apk`).
 *
 * A release is offered when `version_code` is higher than the installed code, or (when no
 * code is supplied) the semantic version is newer than the installed `versionName`.
 * Signer verification happens later in [ApkUpdater] before install.
 */
object UpdateChecker {

    fun versionParts(raw: String): List<Int> =
        raw.trim().removePrefix("v").substringBefore("-").substringBefore("+")
            .split('.').mapNotNull { it.toIntOrNull() }

    fun isNewerVersion(candidate: String, current: String): Boolean {
        val a = versionParts(candidate)
        val b = versionParts(current)
        if (a.isEmpty()) return false
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun isNewer(candidateVersionName: String, candidateCode: Int, currentVersionName: String, currentCode: Int): Boolean =
        if (candidateCode > 0) candidateCode > currentCode else isNewerVersion(candidateVersionName, currentVersionName)

    private fun fetchManifest(url: String): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            conn = c
            c.requestMethod = "GET"
            c.connectTimeout = 12_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Farma-Android/${BuildConfig.VERSION_NAME}")
            if (c.responseCode !in 200..299) null
            else c.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun infoFromManifest(o: JSONObject): UpdateInfo {
        val version = o.optString("version_name", o.optString("version", "")).trim().removePrefix("v")
        val code = o.optInt("version_code", 0)
        return UpdateInfo(
            versionName = version,
            versionCode = code.takeIf { it > 0 },
            apkUrl = o.optString("apk_url", "").ifBlank { BuildConfig.DEFAULT_APK_URL },
            releaseUrl = o.optString("release_url", o.optString("release_page", "")).ifBlank { BuildConfig.DEFAULT_UPDATE_PAGE },
            notes = o.optString("release_notes", o.optString("notes", "")).ifBlank { "A newer version of Farma is ready." },
        )
    }

    private data class PingInfo(
        val version: String,
        val releaseUrl: String,
        val apkUrl: String,
        val releaseNotes: String,
        val versionCode: Int,
    )

    /** Guest ping against the current server (hosted Farma or a self-hosted override). */
    private fun pingServer(rawServerUrl: String): PingInfo? {
        val base = FarmaUrls.normalize(rawServerUrl)
        if (base.isEmpty()) return null
        var conn: HttpURLConnection? = null
        return try {
            val c = URL("$base/api/method/farma.api.ping").openConnection() as HttpURLConnection
            conn = c
            c.requestMethod = "GET"
            c.connectTimeout = 12_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Farma-Android/${BuildConfig.VERSION_NAME}")
            if (c.responseCode !in 200..299) {
                null
            } else {
                val root = JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                val msg = root.optJSONObject("message")
                val version = msg?.optString("version", "")?.trim().orEmpty()
                if (msg == null || version.isEmpty()) {
                    null
                } else {
                    PingInfo(
                        version = version,
                        releaseUrl = msg.optString("release_url", "").trim(),
                        apkUrl = msg.optString("apk_url", "").trim(),
                        releaseNotes = msg.optString("release_notes", "").trim(),
                        versionCode = msg.optInt("version_code", 0),
                    )
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * @param serverUrl effective server (hosted Farma or self-hosted override)
     * @param manifestOverride optional custom update.json URL from Settings (blank = none)
     */
    suspend fun check(
        serverUrl: String?,
        manifestOverride: String = "",
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): UpdateCheck = withContext(Dispatchers.IO) {
        val currentName = currentVersionName.removeSuffix("-test")
        val override = manifestOverride.trim()
        var reachable = false

        if (override.isNotEmpty()) {
            val manifest = fetchManifest(override)
            if (manifest != null) {
                reachable = true
                val info = infoFromManifest(manifest)
                if (info.versionName.isNotBlank() && isNewer(info.versionName, info.versionCode ?: 0, currentName, currentVersionCode)) {
                    return@withContext UpdateCheck(info, "Update available")
                }
            }
        }

        if (!serverUrl.isNullOrBlank()) {
            val ping = pingServer(serverUrl)
            if (ping != null) {
                reachable = true
                if (ping.version.isNotBlank() && isNewer(ping.version, ping.versionCode, currentName, currentVersionCode)) {
                    return@withContext UpdateCheck(
                        UpdateInfo(
                            versionName = ping.version.removePrefix("v"),
                            versionCode = ping.versionCode.takeIf { it > 0 },
                            apkUrl = ping.apkUrl.ifBlank { BuildConfig.DEFAULT_APK_URL },
                            releaseUrl = ping.releaseUrl.ifBlank { BuildConfig.DEFAULT_UPDATE_PAGE },
                            notes = ping.releaseNotes.ifBlank { "A newer version of Farma is ready." },
                        ),
                        "Update available",
                    )
                }
            }
        }

        if (override != BuildConfig.DEFAULT_UPDATE_MANIFEST) {
            val manifest = fetchManifest(BuildConfig.DEFAULT_UPDATE_MANIFEST)
            if (manifest != null) {
                reachable = true
                val info = infoFromManifest(manifest)
                if (info.versionName.isNotBlank() && isNewer(info.versionName, info.versionCode ?: 0, currentName, currentVersionCode)) {
                    return@withContext UpdateCheck(info, "Update available")
                }
            }
        }

        if (reachable) UpdateCheck(null, "You're on the latest version ($currentName).")
        else UpdateCheck(null, "Could not reach an update source. Check your connection, or ask your farm lead for the new APK.")
    }
}
