package app.farma.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.farma.android.data.Account
import app.farma.android.data.Farm
import app.farma.android.data.FarmaRepository
import app.farma.android.data.Feeding
import app.farma.android.data.Ids
import app.farma.android.data.Item
import app.farma.android.data.Livestock
import app.farma.android.data.LivestockEvent
import app.farma.android.data.Member
import app.farma.android.data.MixBatch
import app.farma.android.data.Operation
import app.farma.android.data.OperationStatus
import app.farma.android.data.Prefs
import app.farma.android.data.Ration
import app.farma.android.data.RationPart
import app.farma.android.data.Sample
import app.farma.android.data.StockMove
import app.farma.android.data.StockReasons
import app.farma.android.data.Treatment
import app.farma.android.domain.Dates
import app.farma.android.notify.Reminders
import app.farma.android.sync.FrappeUrls
import app.farma.android.sync.SyncEngine
import app.farma.android.sync.UpdateChecker
import app.farma.android.sync.UpdateInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Observable app state for Compose. All local mutations go through the repository and then
 * refresh the visible lists; network work runs in the store's own coroutine scope.
 */
class FarmaStore(private val context: Context) {
    private val repo = FarmaRepository(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var accounts by mutableStateOf<List<Account>>(emptyList()); private set
    var activeAccount by mutableStateOf<Account?>(null); private set
    var farm by mutableStateOf<Farm?>(null); private set
    var items by mutableStateOf<List<Item>>(emptyList()); private set
    var moves by mutableStateOf<List<StockMove>>(emptyList()); private set
    var livestock by mutableStateOf<List<Livestock>>(emptyList()); private set
    var events by mutableStateOf<List<LivestockEvent>>(emptyList()); private set
    var rations by mutableStateOf<List<Ration>>(emptyList()); private set
    var mixBatches by mutableStateOf<List<MixBatch>>(emptyList()); private set
    var feedings by mutableStateOf<List<Feeding>>(emptyList()); private set
    var operations by mutableStateOf<List<Operation>>(emptyList()); private set
    var treatments by mutableStateOf<List<Treatment>>(emptyList()); private set
    var samples by mutableStateOf<List<Sample>>(emptyList()); private set
    var members by mutableStateOf<List<Member>>(emptyList()); private set

    var loaded by mutableStateOf(false); private set
    var syncing by mutableStateOf(false); private set
    var syncMessage by mutableStateOf(""); private set
    var updateInfo by mutableStateOf<UpdateInfo?>(null); private set
    var checkingUpdate by mutableStateOf(false); private set
    var updateCheckMessage by mutableStateOf(""); private set

    private var closed = false

    val balances: Map<String, Double>
        get() = app.farma.android.domain.ReportBuilder.stockBalances(moves)

    val isLead: Boolean
        get() = activeAccount?.role?.let { it == "Owner" || it == "Manager" } ?: false

    val canRecord: Boolean
        get() = activeAccount?.role?.let { it != "Viewer" } ?: false

    fun actorName(): String = activeAccount?.displayName?.ifBlank { farm?.ownerName } ?: "Farm lead"

    fun close() {
        closed = true
        scope.cancel()
        repo.close()
    }

    fun load() {
        val all = repo.listAccounts()
        accounts = all
        val activeId = Prefs.activeAccountId(context)?.takeIf { id -> all.any { it.id == id } } ?: all.firstOrNull()?.id
        if (activeId != null) Prefs.setActiveAccountId(context, activeId)
        activeAccount = activeId?.let { id -> all.firstOrNull { it.id == id } }
        refreshActive()
        loaded = true
        if (activeAccount != null) {
            Reminders.schedule(context)
            maybeAutoCheckForUpdates()
        }
    }

    private fun refreshActive() {
        val account = activeAccount
        if (account == null) {
            farm = null; items = emptyList(); moves = emptyList(); livestock = emptyList(); events = emptyList()
            rations = emptyList(); mixBatches = emptyList(); feedings = emptyList(); operations = emptyList()
            treatments = emptyList(); samples = emptyList(); members = emptyList()
            return
        }
        val farmId = account.farmId
        farm = repo.getFarm(farmId)
        items = repo.listItems(farmId)
        moves = repo.stockMoves(farmId)
        livestock = repo.listLivestock(farmId)
        events = repo.listEvents(farmId)
        rations = repo.listRations(farmId)
        mixBatches = repo.listMixBatches(farmId)
        feedings = repo.listFeedings(farmId)
        operations = repo.listOperations(farmId)
        treatments = repo.listTreatments(farmId)
        samples = repo.listSamples(farmId)
        members = repo.listMembers(farmId)
    }

    fun refresh() {
        accounts = repo.listAccounts()
        activeAccount = activeAccount?.let { current -> accounts.firstOrNull { it.id == current.id } }
        refreshActive()
    }

    fun switchAccount(id: String) {
        val target = repo.getAccount(id) ?: return
        Prefs.setActiveAccountId(context, target.id)
        activeAccount = target
        refresh()
        reminders()
    }

    fun deleteLocalAccount(accountId: String) {
        // Kept intentionally out of the MVP UI: deleting an offline account would discard
        // unsynced farm records. Users can switch accounts freely instead.
    }

    private fun reminders() {
        if (activeAccount != null) Reminders.schedule(context)
    }

    // ---------------------------------------------------------------- onboarding

    fun startFarm(displayName: String, farmName: String, ownerName: String, currency: String): Result<Account> = runCatching {
        val account = repo.createFarmAccount(displayName, farmName, ownerName, currency)
        Prefs.setActiveAccountId(context, account.id)
        load()
        account
    }

    fun startDemo(): Result<Account> = runCatching {
        val account = repo.createDemoAccount()
        Prefs.setActiveAccountId(context, account.id)
        load()
        account
    }

    suspend fun joinFarm(displayName: String, serverUrl: String, apiKey: String, apiSecret: String, code: String): Result<Unit> {
        if (syncing) return Result.failure(IllegalStateException("A sync is already running. Try again in a moment."))
        syncing = true
        syncMessage = "Joining the farm…"
        val result = runCatching { SyncEngine(repo).join(displayName, serverUrl, apiKey, apiSecret, code) }
        syncing = false
        return result.fold(
            onSuccess = { outcome ->
                Prefs.setActiveAccountId(context, outcome.account.id)
                load()
                syncMessage = outcome.warning.ifBlank { "Connected to ${farm?.name ?: "the farm"}. Your team's records are on this phone now." }
                Result.success(Unit)
            },
            onFailure = { e ->
                syncMessage = e.message ?: "Could not join the farm"
                Result.failure(e)
            }
        )
    }

    // ---------------------------------------------------------------- sync

    fun syncNow() {
        if (syncing) return
        val acc = activeAccount ?: return
        if (!acc.isConnected) {
            syncMessage = "Add your Frappe server, API key and API secret first."
            return
        }
        syncing = true
        syncMessage = "Syncing…"
        scope.launch {
            val result = runCatching { SyncEngine(repo).sync(acc) }
            if (closed) return@launch
            refresh()
            syncing = false
            syncMessage = result.fold(
                onSuccess = { it.message.ifBlank { "Sync complete" } },
                onFailure = { it.message ?: "Sync failed. Your records are safe on this phone; try again." }
            )
        }
    }

    fun connectAndSync(serverUrl: String, apiKey: String, apiSecret: String) {
        val acc = activeAccount ?: return
        if (serverUrl.isBlank() || apiKey.isBlank() || apiSecret.isBlank()) {
            syncMessage = "Add the Frappe server address, API key and API secret."
            return
        }
        repo.updateAccountSync(acc.id, FrappeUrls.normalize(serverUrl), apiKey.trim(), apiSecret.trim())
        refresh()
        syncNow()
    }

    // ---------------------------------------------------------------- local mutations

    fun saveFarmSettings(name: String, currency: String, weightUnit: String, feedBagKg: Double, defaultWithdrawalDays: Int): Result<Farm> = runCatching {
        val current = farm ?: error("No farm is open")
        val updated = current.copy(
            name = name.trim().ifBlank { current.name }, currency = currency.trim().ifBlank { "ZMW" },
            weightUnit = weightUnit.trim().ifBlank { "kg" }, feedBagKg = feedBagKg.coerceAtLeast(0.0),
            defaultWithdrawalDays = defaultWithdrawalDays.coerceAtLeast(0)
        )
        repo.updateFarm(updated).also { refresh() }
    }

    fun saveItem(item: Item, openingQty: Double = 0.0, openingNote: String = "Opening stock"): Result<Item> = runCatching {
        val existing = repo.getItem(item.id)
        val saved = if (existing == null) {
            repo.createItem(item, openingQty, openingNote, actorName())
        } else {
            repo.updateItem(item.copy(createdAt = existing.createdAt))
        }
        refresh(); saved
    }

    fun archiveItem(itemId: String, archived: Boolean): Result<Unit> = runCatching {
        repo.setItemArchived(itemId, archived); refresh(); Unit
    }

    /** One-tap starter for the five feeds used in the standard piggery daily report. */
    fun quickAddCommonFeeds(): Result<Int> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        val existing = items.filter { it.category == app.farma.android.data.Categories.FEED && !it.archived }
            .map { it.name.trim().lowercase() }.toSet()
        val names = listOf("Maize", "No. 3", "Weaner", "Grower", "W. Pellet")
        val now = System.currentTimeMillis()
        var added = 0
        names.forEachIndexed { idx, name ->
            if (name.lowercase() !in existing) {
                repo.createItem(
                    Item(
                        id = Ids.newId(), farmId = account.farmId, name = name,
                        category = app.farma.android.data.Categories.FEED, unit = "Bag", reorderLevel = 0.0,
                        createdAt = now + idx * 10L, updatedAt = now + idx * 10L
                    ),
                    0.0, "", actorName()
                )
                added++
            }
        }
        refresh()
        added
    }

    fun addStock(itemId: String, delta: Double, note: String = "", date: String = Dates.today()): Result<Unit> = runCatching {
        val reason = if (delta >= 0) StockReasons.PURCHASE else StockReasons.ADJUSTMENT
        repo.addStockMove(itemId, delta, reason, note, date, createdBy = actorName()) ?: error("That stock item no longer exists")
        refresh(); Unit
    }

    /** Signed correction without pretending it is a purchase. */
    fun adjustStock(itemId: String, delta: Double, note: String = "", date: String = Dates.today()): Result<Unit> = runCatching {
        repo.addStockMove(itemId, delta, StockReasons.ADJUSTMENT, note, date, createdBy = actorName()) ?: error("That stock item no longer exists")
        refresh(); Unit
    }

    fun saveLivestock(livestock: Livestock): Result<Livestock> = runCatching {
        val existing = repo.getLivestock(livestock.id)
        val saved = if (existing == null) {
            repo.createLivestock(livestock)
        } else {
            // Counts only change through Birth/Mortality/Sold/Culled/Purchase events.
            repo.updateLivestock(
                existing.copy(
                    species = livestock.species, name = livestock.name.trim().ifBlank { livestock.species },
                    category = livestock.category, tag = livestock.tag.trim(), isIndividual = livestock.isIndividual,
                    photoPath = livestock.photoPath, notes = livestock.notes, archived = livestock.archived
                )
            )
        }
        refresh(); saved
    }

    fun archiveLivestock(id: String, archived: Boolean): Result<Unit> = runCatching {
        repo.setLivestockArchived(id, archived); refresh(); Unit
    }

    fun recordEvent(livestockId: String, type: String, count: Int, date: String, note: String = "", photoPath: String = ""): Result<Unit> = runCatching {
        repo.recordLivestockEvent(activeAccount?.farmId ?: error("No farm is open"), livestockId, type, count, date, note, photoPath, actorName())
        refresh(); Unit
    }

    fun saveRation(rationId: String, name: String, outputItemId: String, parts: List<Pair<Item, Double>>, notes: String): Result<Ration> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        require(name.isNotBlank()) { "Give this ration a name" }
        val output = items.firstOrNull { it.id == outputItemId } ?: error("Choose the feed this ration makes")
        val cleanParts = parts.filter { it.second > 0.0 }.map { RationPart(it.first.id, it.first.name, it.second) }
        require(cleanParts.isNotEmpty()) { "Add at least one ingredient with a part greater than zero" }
        val existing = rationId.takeIf { it.isNotBlank() }?.let { repo.getRation(it) }
        val ration = Ration(
            id = existing?.id ?: Ids.newId(), farmId = account.farmId, name = name.trim(), outputItemId = output.id,
            outputItemName = output.name, components = cleanParts, notes = notes.trim(),
            createdAt = existing?.createdAt ?: System.currentTimeMillis()
        )
        repo.saveRation(ration).also { refresh() }
    }

    fun recordMix(ration: Ration, outputQty: Double, date: String, note: String = "", photoPath: String = ""): Result<MixBatch> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        repo.recordMix(account.farmId, ration, outputQty, date, note, photoPath, actorName()).also { refresh() }
    }

    fun recordFeeding(livestock: Livestock, feedItem: Item, qty: Double, date: String, meal: String, note: String = "", photoPath: String = ""): Result<Feeding> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        repo.recordFeeding(account.farmId, livestock, feedItem, qty, date, meal, note, photoPath, actorName()).also { refresh() }
    }

    fun scheduleOperation(
        templateKey: String, activity: String, icon: String, scopeType: String, scopeId: String, scopeLabel: String,
        date: String, nextDate: String, repeatDays: Int?, notes: String
    ): Result<Operation> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        require(activity.isNotBlank()) { "Give this activity a name" }
        require(date.isNotBlank()) { "Choose a date" }
        val now = System.currentTimeMillis()
        repo.createOperation(
            Operation(
                id = Ids.newId(), farmId = account.farmId, templateKey = templateKey, activity = activity.trim(),
                icon = icon.ifBlank { "📋" }, scopeType = scopeType, scopeId = scopeId, scopeLabel = scopeLabel,
                date = date, nextDate = nextDate, repeatDays = repeatDays, status = OperationStatus.PENDING,
                notes = notes.trim(), createdBy = actorName(), createdAt = now, updatedAt = now
            )
        ).also { refresh() }
    }

    fun completeOperation(id: String, note: String = "", photoPath: String = "", nextDate: String = ""): Result<Unit> = runCatching {
        repo.completeOperation(id, note, photoPath, nextDate) ?: error("That activity no longer exists")
        refresh(); Unit
    }

    fun rescheduleOperation(id: String, newDate: String): Result<Unit> = runCatching {
        repo.rescheduleOperation(id, newDate) ?: error("That activity no longer exists")
        refresh(); Unit
    }

    fun skipOperation(id: String): Result<Unit> = runCatching {
        repo.skipOperation(id) ?: error("That activity no longer exists")
        refresh(); Unit
    }

    fun saveTreatment(tx: Treatment): Result<Treatment> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        require(tx.diagnosis.isNotBlank()) { "Add a short diagnosis or reason" }
        require(tx.medicineItemId.isNotBlank()) { "Choose a medicine from stock" }
        require(tx.qtyUsed > 0.0) { "Enter how much medicine was used" }
        repo.saveTreatment(tx.copy(farmId = account.farmId, treatedBy = actorName())).also { refresh() }
    }

    fun markFollowUpDone(id: String): Result<Unit> = runCatching {
        repo.markFollowUpDone(id) ?: error("That treatment no longer exists")
        refresh(); Unit
    }

    fun saveSample(sample: Sample): Result<Sample> = runCatching {
        val account = activeAccount ?: error("No farm is open")
        require(sample.date.isNotBlank()) { "Choose a date" }
        if (sample.type == "Weigh-in") {
            require(sample.avgWeight != null && sample.avgWeight > 0.0) { "Enter the average weight in kg" }
            require(sample.sampleCount > 0) { "Enter how many animals were weighed" }
        } else {
            require(sample.description.isNotBlank()) { "Describe what was sampled" }
        }
        repo.saveSample(sample.copy(farmId = account.farmId, createdBy = actorName())).also { refresh() }
    }

    // ---------------------------------------------------------------- updates

    private fun maybeAutoCheckForUpdates() {
        val now = System.currentTimeMillis()
        if (now - Prefs.lastUpdateCheck(context) < 24L * 60 * 60 * 1000) return
        checkForUpdates(manual = false)
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (checkingUpdate) return
        checkingUpdate = true
        if (manual) updateCheckMessage = "Checking for updates…"
        scope.launch {
            val acc = activeAccount
            val result = UpdateChecker.check(
                serverUrl = acc?.serverUrl, apiKey = acc?.apiKey ?: "", apiSecret = acc?.apiSecret ?: "",
                manifestOverride = Prefs.updateManifestUrl(context)
            )
            if (closed) return@launch
            Prefs.setLastUpdateCheck(context, System.currentTimeMillis())
            checkingUpdate = false
            if (result.update != null) {
                updateInfo = result.update
                updateCheckMessage = "Update available: v${result.update.versionName}"
            } else {
                updateCheckMessage = if (manual) result.message else ""
            }
        }
    }

    fun dismissUpdate() { updateInfo = null }

    fun setUpdateManifest(url: String) {
        Prefs.setUpdateManifestUrl(context, url)
        updateCheckMessage = if (url.isBlank()) "Using server and built-in update sources." else "Update source saved: $url"
    }

    fun updateManifest(): String = Prefs.updateManifestUrl(context)
}
