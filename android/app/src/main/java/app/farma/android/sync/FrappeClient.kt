package app.farma.android.sync

import app.farma.android.data.Farm
import app.farma.android.data.Member
import app.farma.android.data.Roles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class FrappeException(message: String) : Exception(message)

data class ServerPingInfo(
    val version: String,
    val releaseUrl: String,
    val apkUrl: String,
    val releaseNotes: String,
    val versionCode: Int = 0,
    val updateManifestUrl: String = ""
)

data class PushResult(
    val entity: String,
    val recordId: String,
    val accepted: Boolean,
    val reason: String,
    val detail: String
)

data class PushResponse(val results: List<PushResult>, val serverTimeMs: Long)

data class PulledRecord(val entity: String, val recordId: String, val updatedAt: Long, val payload: JSONObject)

data class PullResponse(
    val farmPayload: JSONObject?,
    val role: String,
    val members: List<Member>,
    val records: List<PulledRecord>,
    val user: String = ""
)

data class JoinResponse(
    val farmPayload: JSONObject,
    val role: String,
    val members: List<Member>,
    val user: String = ""
)

object FrappeUrls {
    fun normalize(raw: String): String {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        return s
    }
}

/** Minimal Frappe REST client using token auth (API key + secret). */
class FrappeClient(rawBaseUrl: String, private val apiKey: String, private val apiSecret: String) {
    private val base = FrappeUrls.normalize(rawBaseUrl)

    private fun formEncode(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun request(method: String, path: String, params: Map<String, String>? = null, authenticated: Boolean = true): JSONObject {
        if (base.isEmpty()) throw FrappeException("Add your Frappe server address first")
        val url = URL("$base/api/method/$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 35_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Farma-Android/${app.farma.android.BuildConfig.VERSION_NAME}")
            if (authenticated && apiKey.isNotBlank() && apiSecret.isNotBlank()) {
                setRequestProperty("Authorization", "token $apiKey:$apiSecret")
            }
            if (method == "POST") {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
        }
        try {
            if (method == "POST" && params != null) {
                conn.outputStream.use { out -> out.write(formEncode(params).toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw FrappeException(serverMessage(body, code))
            val root = try { JSONObject(body) } catch (_: Exception) { throw FrappeException("The server sent an unexpected reply. Check the server address.") }
            if (!root.isNull("exc") && root.opt("exc") != null) throw FrappeException(serverMessage(body, code))
            return root
        } catch (e: FrappeException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw FrappeException("The server took too long to answer. Check your connection and try again.")
        } catch (e: java.net.UnknownHostException) {
            throw FrappeException("Could not reach the server. Check the address and your internet connection.")
        } catch (e: java.io.IOException) {
            throw FrappeException("Could not reach the server. Check your connection and try again.")
        } finally {
            conn.disconnect()
        }
    }

    private fun messageOf(root: JSONObject): JSONObject =
        root.optJSONObject("message") ?: throw FrappeException("The server did not return the expected data")

    /** Guest-capable ping. Used by the updater before any account exists. */
    suspend fun ping(): ServerPingInfo? = withContext(Dispatchers.IO) {
        try {
            val msg = messageOf(request("GET", "farma.api.ping", authenticated = apiKey.isNotBlank() && apiSecret.isNotBlank()))
            val version = msg.optString("version", "").trim()
            if (version.isEmpty()) null else ServerPingInfo(
                version = version,
                releaseUrl = msg.optString("release_url", "").trim(),
                apkUrl = msg.optString("apk_url", "").trim(),
                releaseNotes = msg.optString("release_notes", "").trim(),
                versionCode = msg.optInt("version_code", 0),
                updateManifestUrl = msg.optString("update_manifest_url", "").trim()
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun joinFarm(code: String): JoinResponse = withContext(Dispatchers.IO) {
        val msg = messageOf(request("POST", "farma.api.join_farm", mapOf("code" to code.trim().uppercase())))
        val farmJson = msg.optJSONObject("farm") ?: throw FrappeException("The farm code was accepted but no farm was returned")
        val role = msg.optString("role", Roles.WORKER).ifBlank { Roles.WORKER }
        JoinResponse(
            farmPayload = farmJson,
            role = role,
            members = parseMembers(msg.optJSONArray("members"), SyncCodec.readString(farmJson, "id")),
            user = msg.optString("user", "")
        )
    }

    suspend fun push(farmCode: String, records: List<SyncRecord>): PushResponse = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("entity", r.entity); put("record_id", r.recordId); put("payload", r.payload)
                    put("updated_at", r.updatedAt)
                }
            )
        }
        val msg = messageOf(
            request(
                "POST", "farma.api.sync_push",
                mapOf("farm_code" to farmCode, "records" to arr.toString())
            )
        )
        val results = ArrayList<PushResult>()
        val res = msg.optJSONArray("results") ?: JSONArray()
        for (i in 0 until res.length()) {
            val o = res.optJSONObject(i) ?: continue
            results += PushResult(
                entity = o.optString("entity", ""), recordId = o.optString("record_id", ""),
                accepted = SyncCodec.readBool(o, "accepted", false), reason = o.optString("reason", ""),
                detail = o.optString("detail", "")
            )
        }
        PushResponse(results, msg.optLong("server_time_ms", System.currentTimeMillis()))
    }

    suspend fun pull(farmCode: String): PullResponse = withContext(Dispatchers.IO) {
        val msg = messageOf(request("POST", "farma.api.sync_pull", mapOf("farm_code" to farmCode)))
        val farmJson = msg.optJSONObject("farm")
        val farmId = farmJson?.let { SyncCodec.readString(it, "id") } ?: ""
        val records = ArrayList<PulledRecord>()
        val arr = msg.optJSONArray("records") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val payload = o.optJSONObject("payload") ?: continue
            val entity = o.optString("entity", "")
            val id = o.optString("record_id", SyncCodec.readString(payload, "id"))
            val updatedAt = o.optLong("updated_at", SyncCodec.readLong(payload, "updated_at"))
            if (entity.isNotBlank() && id.isNotBlank()) records += PulledRecord(entity, id, updatedAt, payload)
        }
        PullResponse(
            farmPayload = farmJson,
            role = msg.optString("role", ""),
            members = parseMembers(msg.optJSONArray("members"), farmId),
            records = records,
            user = msg.optString("user", "")
        )
    }

    private fun parseMembers(arr: JSONArray?, farmId: String): List<Member> {
        val out = ArrayList<Member>()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val user = o.optString("user", "")
            val id = o.optString("id", "").ifBlank { "$farmId:$user" }
            out += Member(
                id = id, farmId = o.optString("farm_id", farmId), user = user,
                displayName = o.optString("display_name", user.substringBefore("@")),
                role = o.optString("role", Roles.WORKER), active = SyncCodec.readBool(o, "active", true),
                updatedAt = o.optLong("updated_at", 0L)
            )
        }
        return out
    }
}

/** Turns Frappe's HTML/JSON error payloads into a short, human-readable message. */
internal fun serverMessage(body: String, code: Int): String {
    var msg = ""
    try {
        val o = JSONObject(body)
        val excType = o.optString("exc_type", "")
        if (excType == "PermissionError" || code == 403) {
            return "Permission denied. Ask the farm lead to add you to this farm, or check your API key and secret."
        }
        val rawServer = o.optString("_server_messages", "")
        if (rawServer.isNotBlank()) {
            try {
                val arr = JSONArray(rawServer)
                if (arr.length() > 0) {
                    val first = arr.optString(0)
                    val inner = try { JSONObject(first).optString("message", first) } catch (_: Exception) { first }
                    msg = stripHtml(inner)
                }
            } catch (_: Exception) {
            }
        }
        if (msg.isBlank()) msg = stripHtml(o.optString("exception", "").ifBlank { o.optString("message", "") })
        if (msg.isBlank()) msg = stripHtml(o.optString("exc", ""))
    } catch (_: Exception) {
        msg = stripHtml(body)
    }
    if (msg.isBlank()) msg = if (code == 401 || code == 403) "Sign-in failed. Check the server, API key and API secret." else "The server returned an error ($code)."
    msg = msg.replace(Regex("\\s+"), " ").trim()
    if (msg.startsWith("frappe.exceptions.")) msg = msg.substringAfterLast(".")
    return msg.take(240)
}

private fun stripHtml(input: String): String =
    input.replace(Regex("<[^>]*>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").trim()
