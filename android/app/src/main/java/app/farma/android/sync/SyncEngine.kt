package app.farma.android.sync

import app.farma.android.data.Account
import app.farma.android.data.FarmaRepository
import app.farma.android.data.Ids
import app.farma.android.data.Roles
import app.farma.android.data.SyncOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Push-then-pull snapshot sync. Local writes always win locally until the server has a
 * newer copy; append-only stock moves and idempotent UUIDs make retries safe.
 */
class SyncEngine(private val repo: FarmaRepository) {

    data class JoinOutcome(val account: Account, val warning: String = "")

    suspend fun join(
        displayName: String, serverUrl: String, apiKey: String, apiSecret: String, code: String
    ): JoinOutcome = withContext(Dispatchers.IO) {
        val cleaned = FrappeUrls.normalize(serverUrl)
        require(cleaned.isNotEmpty()) { "Add your Frappe server address" }
        require(apiKey.isNotBlank() && apiSecret.isNotBlank()) { "Add your Frappe API key and API secret" }
        require(code.trim().length >= 4) { "Enter the farm code from your farm lead" }
        val client = FrappeClient(cleaned, apiKey.trim(), apiSecret.trim())
        val joined = client.joinFarm(code)
        val payload = joined.farmPayload
        val farmId = SyncCodec.readString(payload, "id")
        if (farmId.isBlank()) throw FrappeException("The farm code returned an invalid farm. Ask the farm lead to check the server.")
        val remoteUpdated = SyncCodec.readLong(payload, "updated_at").takeIf { it > 0 } ?: System.currentTimeMillis()
        repo.applyRemoteFarm(payload, remoteUpdated)
        if (joined.members.isNotEmpty()) repo.replaceMembers(farmId, joined.members)
        val now = System.currentTimeMillis()
        val account = Account(
            id = Ids.newId(), farmId = farmId,
            displayName = displayName.trim().ifBlank { joined.user.ifBlank { "Team member" } },
            role = joined.role.ifBlank { Roles.WORKER }, serverUrl = cleaned,
            apiKey = apiKey.trim(), apiSecret = apiSecret.trim(), createdAt = now,
            farmName = SyncCodec.readString(payload, "name", "Farm")
        )
        repo.insertAccount(account)
        val warning = try {
            val outcome = sync(account)
            if (outcome.ok) "" else outcome.message
        } catch (e: Exception) {
            "Joined the farm, but syncing the latest records failed: ${e.message ?: "try Sync now"}"
        }
        JoinOutcome(repo.getAccount(account.id) ?: account, warning)
    }

    suspend fun sync(account: Account): SyncOutcome = withContext(Dispatchers.IO) {
        if (!account.isConnected) throw FrappeException("Connect this farm to your Frappe server first")
        val farm = repo.getFarm(account.farmId) ?: throw FrappeException("This farm is missing on the phone")
        val client = FrappeClient(account.serverUrl, account.apiKey, account.apiSecret)
        var pushed = 0
        var pulled = 0
        var invalid = 0
        val notes = ArrayList<String>()
        val now = System.currentTimeMillis()

        // 1. The farm record goes first: a first sync creates the farm on Frappe.
        val farmRecord = SyncRecord("farm", farm.id, farm.updatedAt, SyncCodec.encodeFarm(farm))
        val farmPush = client.push(farm.code, listOf(farmRecord))
        farmPush.results.firstOrNull()?.let { result ->
            if (result.accepted) {
                repo.markSynced("farm", farm.id, farm.updatedAt)
                pushed++
            } else if (result.reason == "newer_on_server") {
                // Pull below replaces local settings with the newer server copy.
            } else {
                invalid++
                val detail = result.detail.ifBlank { result.reason.ifBlank { "the server rejected the farm settings" } }
                notes += "Farm settings not saved on server: $detail"
            }
        }

        // 2. Push dirty rows in batches of at most 100.
        val dirty = repo.dirtyRecords(account.farmId)
        dirty.chunked(100).forEach { batch ->
            val response = client.push(farm.code, batch)
            val byKey = batch.associateBy { it.entity to it.recordId }
            response.results.forEach { result ->
                val source = byKey[result.entity to result.recordId]
                if (result.accepted) {
                    if (source != null) repo.markSynced(result.entity, result.recordId, source.updatedAt)
                    pushed++
                } else if (result.reason == "newer_on_server") {
                    // Leave dirty; the pull below overwrites with the newer server copy.
                } else {
                    invalid++
                    val detail = result.detail.ifBlank { result.reason.ifBlank { "invalid record" } }
                    if (notes.size < 3) notes += "${result.entity} not saved on server: $detail"
                }
            }
        }

        // 3. Pull the snapshot and merge under last-write-wins (stock moves insert-only).
        val snapshot = client.pull(farm.code)
        snapshot.farmPayload?.let { payload ->
            val remoteUpdated = SyncCodec.readLong(payload, "updated_at").takeIf { it > 0 } ?: now
            repo.applyRemoteFarm(payload, remoteUpdated)
        }
        if (snapshot.members.isNotEmpty()) repo.replaceMembers(account.farmId, snapshot.members)
        var mergeFailures = 0
        snapshot.records.forEach { rec ->
            if (rec.entity == "farm" || rec.entity == "member") return@forEach
            try {
                val applied = repo.applyRemote(rec.entity, rec.payload, rec.updatedAt, account.farmId)
                if (applied) pulled++
            } catch (e: Exception) {
                mergeFailures++
                if (notes.size < 4) notes += "A server ${rec.entity} record could not be read: ${e.message ?: "bad data"}"
            }
        }

        val role = snapshot.role.ifBlank { account.role }
        val ok = invalid == 0 && mergeFailures == 0
        val message = when {
            notes.isNotEmpty() -> notes.joinToString(" · ").take(500)
            else -> "Synced ${pushed} up, ${pulled} down"
        }
        val latestFarmName = repo.getFarm(account.farmId)?.name ?: ""
        repo.updateAccountAfterSync(account.id, role, now, message, latestFarmName)
        SyncOutcome(ok = ok, pushed = pushed, pulled = pulled, message = message)
    }
}
