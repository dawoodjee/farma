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
    val notes: String
)

data class UpdateCheck(val update: UpdateInfo?, val message: String)

/**
 * Update sources, in order: an explicit manifest URL, the connected Frappe server's
 * farma.api.ping, then the built-in release manifest. A server ping can point at the
 * same release page/APK used by GitHub releases; self-hosters can host update.json.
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

    private fun isNewer(candidateVersionName: String, candidateCode: Int, currentVersionName: String, currentCode: Int): Boolean {
        return if (candidateCode > 0) candidateCode > currentCode else isNewerVersion(candidateVersionName, currentVersionName)
    }

    private fun fetchManifest(url: String): JSONObject? = try {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Farma-Android/${BuildConfig.VERSION_NAME}")
        }
        try {
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    private fun infoFromManifest(o: JSONObject): UpdateInfo {
        val version = o.optString("version_name", o.optString("version", "")).trim().removePrefix("v")
        val code = o.optInt("version_code", 0)
        return UpdateInfo(
            versionName = version,
            versionCode = code.takeIf { it > 0 },
            apkUrl = o.optString("apk_url", "").ifBlank { BuildConfig.DEFAULT_APK_URL },
            releaseUrl = o.optString("release_url", o.optString("release_page", "")).ifBlank { BuildConfig.DEFAULT_UPDATE_PAGE },
            notes = o.optString("release_notes", o.optString("notes", "")).ifBlank { "A newer version of Farma is ready." }
        )
    }

    /**
     * @param serverUrl connected Frappe site (optional)
     * @param manifestOverride optional custom update.json URL stored in app settings
     * @param allowServerFallback true for the user-invoked check; auto checks use it too
     */
    suspend fun check(
        serverUrl: String?,
        apiKey: String = "",
        apiSecret: String = "",
        manifestOverride: String = "",
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        allowServerFallback: Boolean = true
    ): UpdateCheck = withContext(Dispatchers.IO) {
        val currentName = currentVersionName.removeSuffix("-test")
        val sourcesTried = ArrayList<String>()
        var reachable = false

        val override = manifestOverride.trim()
        if (override.isNotEmpty()) {
            sourcesTried += "custom manifest"
            val manifest = fetchManifest(override)
            if (manifest != null) {
                reachable = true
                val info = infoFromManifest(manifest)
                if (info.versionName.isNotBlank() && isNewer(info.versionName, info.versionCode ?: 0, currentName, currentVersionCode)) {
                    return@withContext UpdateCheck(info, "Update available")
                }
            }
        }

        if (allowServerFallback && !serverUrl.isNullOrBlank()) {
            sourcesTried += "server"
            val normalized = FrappeUrls.normalize(serverUrl)
            val client = FrappeClient(normalized, apiKey, apiSecret)
            val ping = client.ping()
            if (ping != null) {
                reachable = true
                if (ping.version.isNotBlank() && isNewer(ping.version, ping.versionCode, currentName, currentVersionCode)) {
                    return@withContext UpdateCheck(
                        UpdateInfo(
                            versionName = ping.version.removePrefix("v"), versionCode = ping.versionCode.takeIf { it > 0 },
                            apkUrl = ping.apkUrl.ifBlank { BuildConfig.DEFAULT_APK_URL },
                            releaseUrl = ping.releaseUrl.ifBlank { BuildConfig.DEFAULT_UPDATE_PAGE },
                            notes = ping.releaseNotes.ifBlank { "A newer version of Farma is ready." }
                        ),
                        "Update available"
                    )
                }
            }
        }

        if (override.isEmpty() || override != BuildConfig.DEFAULT_UPDATE_MANIFEST) {
            sourcesTried += "release manifest"
            val manifest = fetchManifest(BuildConfig.DEFAULT_UPDATE_MANIFEST)
            if (manifest != null) {
                reachable = true
                val info = infoFromManifest(manifest)
                if (info.versionName.isNotBlank() && isNewer(info.versionName, info.versionCode ?: 0, currentName, currentVersionCode)) {
                    return@withContext UpdateCheck(info, "Update available")
                }
            }
        }

        if (reachable) UpdateCheck(null, "You're on the latest version (${currentName}).")
        else UpdateCheck(null, "Could not reach an update source. Check your connection, or ask your farm lead for the new APK.")
    }
}
