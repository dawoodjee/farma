package app.farma.android.sync

import app.farma.android.BuildConfig
import app.farma.android.data.Report
import app.farma.android.domain.ReportCodec
import app.farma.android.domain.ReportFormatException
import app.farma.android.domain.SaveOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** The server answered, but not in a way the contract describes (treated as a transient sync error). */
class ApiException(message: String) : Exception(message)

/** The server could not be reached at all (offline / DNS / timeout / TLS). */
class NetworkException(message: String) : Exception(message)

sealed interface PullResult {
    data class Found(val farmName: String, val reports: List<Report>) : PullResult
    data class NotFound(val message: String) : PullResult
}

/** Base-URL helpers for the hosted server and self-hosted overrides. */
object FarmaUrls {
    private val SCHEME_WITH_SLASHES = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
    private val SCHEME_COLON = Regex("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$")
    private val HOST_PORT = Regex("^\\d+(/.*)?$")

    /**
     * Trim, default to https when no scheme is given, lowercase the scheme and strip trailing
     * slashes. "" stays "". A bare `host:port` (e.g. `localhost:8000`) counts as a host, not
     * as a scheme; other schemes (ftp://, mailto:) are preserved so validation can reject them.
     */
    fun normalize(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!SCHEME_WITH_SLASHES.containsMatchIn(s)) s = "https://$s"
        val schemeEnd = s.indexOf("://")
        if (schemeEnd > 0) s = s.substring(0, schemeEnd).lowercase(Locale.ROOT) + s.substring(schemeEnd)
        return s.trimEnd('/')
    }

    /** Blank is valid (the caller substitutes the hosted default). */
    fun validateServer(raw: String): String? = validateHttpUrl(raw, "server address")

    fun validateManifest(raw: String): String? = validateHttpUrl(raw, "update manifest link")

    private fun validateHttpUrl(raw: String, label: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.any { it.isWhitespace() }) return "Enter a valid $label, like https://farma.example.com."
        if (!SCHEME_WITH_SLASHES.containsMatchIn(s)) {
            // Reject non-http schemes written without slashes (mailto:, javascript:, ftp:),
            // but allow a bare host:port such as localhost:8000.
            val colon = SCHEME_COLON.matchEntire(s)
            if (colon != null && !HOST_PORT.matches(colon.groupValues[2])) {
                return "The $label must start with http:// or https://."
            }
        }
        val uri = try {
            URI(normalize(s))
        } catch (_: Exception) {
            return "Enter a valid $label, like https://farma.example.com."
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return "The $label must start with http:// or https://."
        if (uri.host.isNullOrBlank()) return "Enter a valid $label, like https://farma.example.com."
        if (uri.query != null || uri.fragment != null) return "Use the base $label, without ? or #."
        return null
    }
}

/**
 * Guest client for the two simple-app endpoints. No account, token, email or API key:
 * the farm key travels as a form parameter and is the capability.
 *
 * `POST {base}/api/method/farma.api.<method>`, form-urlencoded, JSON values as JSON strings,
 * Frappe `{"message": {...}}` envelope. Domain validation answers are HTTP 200; network and
 * server-level failures become [NetworkException] / [ApiException] so callers keep local data.
 */
class FarmaApi(rawBaseUrl: String) {
    private val baseUrl: String = FarmaUrls.normalize(rawBaseUrl)
    private val userAgent: String = "Farma-Android/${BuildConfig.VERSION_NAME}"

    suspend fun save(farmKey: String, payloadJson: String): SaveOutcome = withContext(Dispatchers.IO) {
        val message = post("farma.api.daily_report_save", mapOf("farm_key" to farmKey, "report" to payloadJson))
        if (message.optBoolean("accepted", false)) {
            val canonical = message.optJSONObject("report")
                ?: throw ApiException("The server accepted the report but sent an unexpected reply.")
            return@withContext SaveOutcome.Accepted(parseReport(canonical))
        }
        when (message.optString("reason")) {
            "invalid" -> SaveOutcome.Invalid(readErrors(message))
            "stale" -> {
                val canonical = message.optJSONObject("report")
                    ?: throw ApiException("The server sent an unexpected reply. Try again.")
                SaveOutcome.Stale(parseReport(canonical))
            }
            else -> throw ApiException("The server sent an unexpected reply. Try again.")
        }
    }

    suspend fun pull(farmKey: String): PullResult = withContext(Dispatchers.IO) {
        val message = post("farma.api.daily_report_pull", mapOf("farm_key" to farmKey))
        if (!message.optBoolean("found", false)) {
            return@withContext PullResult.NotFound(message.optString("error", "").trim())
        }
        val reports = ArrayList<Report>()
        val array = message.optJSONArray("reports") ?: JSONArray()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: throw ApiException("The server sent a report we could not read. Try again.")
            reports += parseReport(obj)
        }
        reports.sortBy { it.reportDate }
        PullResult.Found(farmName = message.optString("farm_name", "").trim(), reports = reports)
    }

    private fun parseReport(obj: JSONObject): Report = try {
        ReportCodec.fromJson(obj.toString())
    } catch (_: ReportFormatException) {
        throw ApiException("The server sent a report we could not read. Try again.")
    }

    private fun readErrors(message: JSONObject): List<String> {
        val arr = message.optJSONArray("errors")
        val out = ArrayList<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val text = arr.optString(i, "").trim()
                if (text.isNotEmpty()) out += text
            }
        }
        return out.ifEmpty { listOf("The server rejected this report.") }
    }

    private fun post(method: String, params: Map<String, String>): JSONObject {
        if (baseUrl.isEmpty()) throw ApiException("No server address is set. Add one in Settings.")
        val url = try {
            URL("$baseUrl/api/method/$method")
        } catch (_: Exception) {
            throw ApiException("The server address is not valid. Check it in Settings.")
        }
        val body = params.entries.joinToString("&") { (key, value) -> enc(key) + "=" + enc(value) }
        val conn = try {
            url.openConnection() as HttpURLConnection
        } catch (_: Exception) {
            throw NetworkException("Could not reach the server. Check your connection and try again.")
        }
        conn.requestMethod = "POST"
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.doOutput = true
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        conn.setRequestProperty("User-Agent", userAgent)
        try {
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw ApiException(readServerError(text, code))
            val root = try {
                JSONObject(text)
            } catch (_: Exception) {
                throw ApiException("The server sent an unexpected reply. Check the server address and try again.")
            }
            if (root.has("exc") && !root.isNull("exc")) throw ApiException(readServerError(text, code))
            return root.optJSONObject("message")
                ?: throw ApiException("The server sent an unexpected reply. Check the server address and try again.")
        } catch (e: ApiException) {
            throw e
        } catch (e: NetworkException) {
            throw e
        } catch (_: java.net.SocketTimeoutException) {
            throw NetworkException("The server took too long to answer. Check your connection and try again.")
        } catch (_: java.net.UnknownHostException) {
            throw NetworkException("Could not reach the server. Check your internet connection and the server address.")
        } catch (_: java.net.ConnectException) {
            throw NetworkException("Could not reach the server. Check your internet connection and the server address.")
        } catch (_: javax.net.ssl.SSLException) {
            throw NetworkException("Could not connect securely to the server. Check the server address.")
        } catch (_: java.io.IOException) {
            throw NetworkException("Could not reach the server. Check your connection and try again.")
        } finally {
            conn.disconnect()
        }
    }

    /** Best-effort human message from a Frappe error body; never throws. */
    private fun readServerError(body: String, code: Int): String {
        val fallback = "The server could not complete the request (HTTP $code). Try again in a moment."
        if (body.isBlank()) return fallback
        return try {
            val root = JSONObject(body)
            val parts = ArrayList<String>()
            val serverMessages = root.optString("_server_messages", "")
            if (serverMessages.isNotBlank()) {
                try {
                    val outer = JSONArray(serverMessages)
                    for (i in 0 until outer.length()) {
                        val raw = outer.optString(i, "")
                        val text = try {
                            JSONObject(raw).optString("message", "")
                        } catch (_: Exception) {
                            raw
                        }
                        cleanHtml(text).takeIf { it.isNotBlank() }?.let { parts += it }
                    }
                } catch (_: Exception) {
                    cleanHtml(serverMessages).takeIf { it.isNotBlank() }?.let { parts += it }
                }
            }
            if (parts.isEmpty()) {
                val exception = root.optString("exception", "")
                val type = root.optString("exc_type", "")
                val raw = exception.ifBlank { type }
                if (raw.isNotBlank()) {
                    val short = raw.substringAfterLast("Exception:").trim().ifBlank { raw }
                    cleanHtml(short).takeIf { it.isNotBlank() }?.let { parts += it }
                }
            }
            if (parts.isEmpty()) {
                val msg = root.optString("message", "")
                if (msg.isNotBlank()) cleanHtml(msg).takeIf { it.isNotBlank() }?.let { parts += it }
            }
            parts.joinToString(" ").take(400).ifBlank { fallback }
        } catch (_: Exception) {
            fallback
        }
    }

    private fun cleanHtml(raw: String): String =
        raw.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun enc(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)
}
