package app.farma.android

import app.farma.android.data.Report
import app.farma.android.domain.ReportCodec
import app.farma.android.domain.SaveOutcome
import app.farma.android.sync.ApiException
import app.farma.android.sync.FarmaApi
import app.farma.android.sync.NetworkException
import app.farma.android.sync.PullResult
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Wire-level tests for the two simple-app endpoints against a local mock HTTP server. This
 * pins the form encoding, `{"message": ...}` envelope, save accepted/stale/invalid shapes,
 * pull found/not-found shapes and the network-vs-server failure split from the contract,
 * without needing an Android runtime or the real backend.
 */
class FarmaApiTest {
    private lateinit var serverSocket: ServerSocket
    private lateinit var serverThread: Thread
    private val requests = CopyOnWriteArrayList<CapturedRequest>()

    @Volatile
    private var responder: (CapturedRequest) -> MockResponse = { MockResponse(200, "{}") }

    private data class CapturedRequest(
        val method: String,
        val path: String,
        val contentType: String?,
        val authorization: String?,
        val body: String,
    ) {
        val form: Map<String, String>
            get() = body.split('&').filter { it.isNotEmpty() }.associate { pair ->
                val i = pair.indexOf('=')
                URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8) to
                    URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8)
            }
    }

    private data class MockResponse(val code: Int, val body: String)

    private fun baseUrl(): String = "http://127.0.0.1:${serverSocket.localPort}"

    private fun api(): FarmaApi = FarmaApi(baseUrl())

    private fun handle(socket: Socket) {
        socket.soTimeout = 5_000
        val input = BufferedInputStream(socket.getInputStream())
        val requestLine = readLine(input) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val bodyBytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(bodyBytes, read, length - read)
            if (n < 0) break
            read += n
        }
        val parts = requestLine.split(' ')
        val captured = CapturedRequest(
            method = parts.getOrNull(0).orEmpty(),
            path = parts.getOrNull(1)?.substringBefore('?').orEmpty(),
            contentType = headers["content-type"],
            authorization = headers["authorization"],
            body = String(bodyBytes, 0, read, StandardCharsets.UTF_8),
        )
        requests += captured
        val response = responder(captured)
        val payload = response.body.toByteArray(StandardCharsets.UTF_8)
        val head = "HTTP/1.1 ${response.code} ${if (response.code == 200) "OK" else "Error"}\r\n" +
            "Content-Type: application/json\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(head.toByteArray(StandardCharsets.US_ASCII))
        out.write(payload)
        out.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (bytes.size() == 0) null else bytes.toString(StandardCharsets.UTF_8.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) bytes.write(b)
        }
        return bytes.toString(StandardCharsets.UTF_8.name())
    }

    @Before
    fun setUp() {
        requests.clear()
        serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        serverThread = Thread {
            while (!serverSocket.isClosed) {
                try {
                    serverSocket.accept().use { socket -> handle(socket) }
                } catch (_: Exception) {
                    // Socket closed by tearDown; nothing else to serve.
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    @After
    fun tearDown() {
        serverSocket.close()
        serverThread.join(1_000)
    }

    private fun message(vararg pairs: Pair<String, Any?>): String = JSONObject().put("message", JSONObject().apply {
        pairs.forEach { (k, v) -> put(k, v) }
    }).toString()

    private fun canonical(report: Report, id: String = "FR-1", serverUpdatedAt: Long = Fixtures.SERVER_TIME, farmKey: String = "FRM-ABCD-EFGH-JKLM"): JSONObject =
        JSONObject(ReportCodec.toPayloadJson(report)).apply {
            put("id", id)
            put("farm_key", farmKey)
            put("server_updated_at", serverUpdatedAt)
            put("totals", JSONObject().put("livestock", 1))
            put("validation", JSONObject().put("status", "valid").put("version", 1).put("validated_at", serverUpdatedAt))
        }

    // ---- daily_report_save ------------------------------------------------------------

    @Test
    fun `save posts the contract form and accepts a canonical report`() = runBlocking {
        val key = "FRM-ABCD-EFGH-JKLM"
        val sent = Fixtures.contractReport()
        responder = { request ->
            val report = JSONObject(request.form.getValue("report"))
            val stored = canonical(sent, id = "FR-9", serverUpdatedAt = 1_798_640_005_000L)
            assertEquals(649, report.getJSONArray("livestock").getJSONObject(0).getInt("count"))
            // Echo the stored report with the client timestamp it received.
            stored.put("updated_at", report.getLong("updated_at"))
            MockResponse(200, message("accepted" to true, "report" to stored, "server_time_ms" to Fixtures.SERVER_TIME))
        }

        val outcome = api().save(key, ReportCodec.encodePayload(sent))

        assertTrue(outcome is SaveOutcome.Accepted)
        val accepted = (outcome as SaveOutcome.Accepted).report
        assertEquals("FR-9", accepted.serverId)
        assertEquals(1_798_640_005_000L, accepted.serverUpdatedAt)
        assertEquals("Mwamba Piggery", accepted.farmName)
        assertEquals("Chanda", accepted.reporterName)
        assertEquals(sent.livestock, accepted.livestock)
        assertEquals(sent.events, accepted.events)
        assertEquals(sent.feeds, accepted.feeds)
        assertEquals(sent.updatedAt, accepted.updatedAt)

        assertEquals(1, requests.size)
        val request = requests[0]
        assertEquals("POST", request.method)
        assertEquals("/api/method/farma.api.daily_report_save", request.path)
        assertTrue(request.contentType!!.startsWith("application/x-www-form-urlencoded"))
        assertNull("guest submission must not send token auth", request.authorization)
        assertEquals(key, request.form["farm_key"])
        assertEquals(setOf("farm_key", "report"), request.form.keys)
        val sentJson = JSONObject(request.form.getValue("report"))
        assertFalse(sentJson.has("farm_key"))
        assertFalse(sentJson.has("id"))
        assertEquals(1_798_640_000_000L, sentJson.getLong("updated_at"))
    }

    @Test
    fun `save invalid returns the server errors and nothing is treated as stored`() = runBlocking {
        val errors = listOf(
            "feeds[1].used_today: must be a number between 0 and 10000000 with at most 2 decimal places",
            "livestock: at least one species row is required",
        )
        responder = {
            MockResponse(
                200,
                message(
                    "accepted" to false,
                    "reason" to "invalid",
                    "errors" to JSONArray().apply { errors.forEach { put(it) } },
                    "server_time_ms" to Fixtures.SERVER_TIME,
                ),
            )
        }
        val outcome = api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport()))
        assertTrue(outcome is SaveOutcome.Invalid)
        assertEquals(errors, (outcome as SaveOutcome.Invalid).errors)
    }

    @Test
    fun `save invalid without error details still gives a human message`() = runBlocking {
        responder = {
            MockResponse(
                200,
                message(
                    "accepted" to false,
                    "reason" to "invalid",
                    "errors" to JSONArray(),
                    "server_time_ms" to Fixtures.SERVER_TIME,
                ),
            )
        }
        val outcome = api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport()))
        assertTrue(outcome is SaveOutcome.Invalid)
        val errors = (outcome as SaveOutcome.Invalid).errors
        assertTrue(errors.isNotEmpty())
        assertTrue(errors[0].isNotBlank())
    }

    @Test
    fun `save stale returns the server canonical report`() = runBlocking {
        val serverReport = Fixtures.contractReport(updatedAt = 1_798_640_999_000L).copy(
            farmName = "Mwamba Piggery",
            serverId = "FR-STALE",
            serverUpdatedAt = 1_798_641_000_000L,
        )
        responder = {
            MockResponse(
                200,
                message(
                    "accepted" to false,
                    "reason" to "stale",
                    "report" to canonical(serverReport, id = "FR-STALE", serverUpdatedAt = 1_798_641_000_000L),
                    "errors" to JSONArray(),
                    "server_time_ms" to Fixtures.SERVER_TIME,
                ),
            )
        }
        val outcome = api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport()))
        assertTrue(outcome is SaveOutcome.Stale)
        val canonical = (outcome as SaveOutcome.Stale).report
        assertEquals("FR-STALE", canonical.serverId)
        assertEquals(1_798_640_999_000L, canonical.updatedAt)
        assertEquals(1_798_641_000_000L, canonical.serverUpdatedAt)
    }

    @Test
    fun `save with an unknown response shape is a server error not a clean report`() = runBlocking {
        responder = { MockResponse(200, message("accepted" to false, "reason" to "weird")) }
        val error = assertThrows(ApiException::class.java) {
            runBlocking { api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport())) }
        }
        assertTrue(error.message!!.isNotBlank())

        responder = { MockResponse(200, message("accepted" to true, "report" to "not-an-object")) }
        assertThrows(ApiException::class.java) {
            runBlocking { api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport())) }
        }

        responder = { MockResponse(200, "not json") }
        assertThrows(ApiException::class.java) {
            runBlocking { api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport())) }
        }
        Unit
    }

    @Test
    fun `save with an unreadable canonical report is a server error`() = runBlocking {
        responder = {
            val bad = canonical(Fixtures.contractReport()).apply { put("farm_name", "   ") }
            MockResponse(200, message("accepted" to true, "report" to bad))
        }
        val error = assertThrows(ApiException::class.java) {
            runBlocking { api().save("FRM-ABCD-EFGH-JKLM", ReportCodec.encodePayload(Fixtures.contractReport())) }
        }
        assertTrue(error.message!!.contains("could not read"))
    }

    // ---- daily_report_pull ------------------------------------------------------------

    @Test
    fun `pull posts the farm key and returns reports sorted by date`() = runBlocking {
        val later = Fixtures.contractReport(date = "2026-12-30", updatedAt = 2_000L).copy(serverId = "FR-2", serverUpdatedAt = 3_000L)
        val earlier = Fixtures.contractReport(date = "2026-12-29", updatedAt = 1_000L).copy(serverId = "FR-1", serverUpdatedAt = 2_000L)
        responder = {
            MockResponse(
                200,
                message(
                    "found" to true,
                    "farm_key" to "FRM-ABCD-EFGH-JKLM",
                    "farm_name" to "Mwamba Piggery",
                    // Deliberately out of order (the server normally sorts ascending).
                    "reports" to JSONArray().put(canonical(later, id = "FR-2", serverUpdatedAt = 3_000L)).put(canonical(earlier, id = "FR-1", serverUpdatedAt = 2_000L)),
                    "server_time_ms" to Fixtures.SERVER_TIME,
                ),
            )
        }
        val result = api().pull("FRM-ABCD-EFGH-JKLM")
        assertTrue(result is PullResult.Found)
        val found = result as PullResult.Found
        assertEquals("Mwamba Piggery", found.farmName)
        assertEquals(listOf("2026-12-29", "2026-12-30"), found.reports.map { it.reportDate })
        assertEquals(listOf("FR-1", "FR-2"), found.reports.map { it.serverId })
        assertEquals(listOf(2_000L, 3_000L), found.reports.map { it.serverUpdatedAt })
        assertEquals(649, found.reports[0].livestock[0].count)

        assertEquals(1, requests.size)
        val request = requests[0]
        assertEquals("POST", request.method)
        assertEquals("/api/method/farma.api.daily_report_pull", request.path)
        assertNull(request.authorization)
        assertEquals(mapOf("farm_key" to "FRM-ABCD-EFGH-JKLM"), request.form)
    }

    @Test
    fun `pull not found is a clean domain answer`() = runBlocking {
        responder = {
            MockResponse(
                200,
                message("found" to false, "reports" to JSONArray(), "error" to "farm not found"),
            )
        }
        val result = api().pull("FRM-ZZZZ-ZZZZ-ZZZZ")
        assertTrue(result is PullResult.NotFound)
        assertEquals("farm not found", (result as PullResult.NotFound).message)
    }

    @Test
    fun `pull with an empty report list is found`() = runBlocking {
        responder = { MockResponse(200, message("found" to true, "farm_name" to "Empty Farm", "reports" to JSONArray())) }
        val result = api().pull("FRM-ABCD-EFGH-JKLM")
        assertTrue(result is PullResult.Found)
        assertTrue((result as PullResult.Found).reports.isEmpty())
        assertEquals("Empty Farm", result.farmName)
    }

    @Test
    fun `pull with an unreadable report fails instead of silently dropping it`() = runBlocking {
        responder = {
            val bad = canonical(Fixtures.contractReport()).apply { put("livestock", JSONArray()) }
            MockResponse(200, message("found" to true, "farm_name" to "Mwamba Piggery", "reports" to JSONArray().put(bad)))
        }
        assertThrows(ApiException::class.java) {
            runBlocking { api().pull("FRM-ABCD-EFGH-JKLM") }
        }
        Unit
    }

    // ---- failure classification -------------------------------------------------------

    @Test
    fun `non-2xx responses become server errors with a readable message`() = runBlocking {
        val serverMessages = JSONArray().put(JSONObject().put("message", "boom: rate limited").toString()).toString()
        responder = {
            MockResponse(500, JSONObject().put("_server_messages", serverMessages).put("exception", "frappe.exceptions.ValidationError: boom").toString())
        }
        val error = assertThrows(ApiException::class.java) {
            runBlocking { api().pull("FRM-ABCD-EFGH-JKLM") }
        }
        assertTrue("message was ${error.message}", error.message!!.contains("boom"))

        responder = { MockResponse(404, "<html>not found</html>") }
        val notFound = assertThrows(ApiException::class.java) {
            runBlocking { api().pull("FRM-ABCD-EFGH-JKLM") }
        }
        assertTrue(notFound.message!!.contains("HTTP 404"))
    }

    @Test
    fun `an unreachable server becomes a network error`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val error = assertThrows(NetworkException::class.java) {
            runBlocking { FarmaApi("http://127.0.0.1:$port").pull("FRM-ABCD-EFGH-JKLM") }
        }
        assertTrue(error.message!!.isNotBlank())
    }

    @Test
    fun `empty base url is rejected without a network call`() = runBlocking {
        val error = assertThrows(ApiException::class.java) {
            runBlocking { FarmaApi("   ").pull("FRM-ABCD-EFGH-JKLM") }
        }
        assertTrue(error.message!!.isNotBlank())
        assertTrue(requests.isEmpty())
    }
}
