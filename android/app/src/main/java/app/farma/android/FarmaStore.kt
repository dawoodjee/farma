package app.farma.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.farma.android.data.EventKind
import app.farma.android.data.FarmaRepository
import app.farma.android.data.FeedRow
import app.farma.android.data.LivestockRow
import app.farma.android.data.MAX_COUNT
import app.farma.android.data.MAX_FARM_NAME_LEN
import app.farma.android.data.MAX_FEED_NAME_LEN
import app.farma.android.data.MAX_FEED_ROWS
import app.farma.android.data.MAX_LIVESTOCK_ROWS
import app.farma.android.data.MAX_REPORTER_NAME_LEN
import app.farma.android.data.MAX_SPECIES_LEN
import app.farma.android.data.Profile
import app.farma.android.data.Report
import app.farma.android.domain.CountParse
import app.farma.android.domain.Dates
import app.farma.android.domain.FarmKey
import app.farma.android.domain.FeedMath
import app.farma.android.domain.FeedUpdate
import app.farma.android.domain.InputRules
import app.farma.android.domain.Invite
import app.farma.android.domain.QtyParse
import app.farma.android.domain.ReportFormatter
import app.farma.android.domain.ReportMerge
import app.farma.android.domain.ReportSeeder
import app.farma.android.domain.ReportValidator
import app.farma.android.domain.SyncPillKind
import app.farma.android.domain.SyncStatus
import app.farma.android.sync.ApiException
import app.farma.android.sync.FarmaApi
import app.farma.android.sync.FarmaUrls
import app.farma.android.sync.NetworkException
import app.farma.android.sync.PullResult
import app.farma.android.sync.ReportSync
import app.farma.android.sync.SyncKind
import app.farma.android.sync.SyncOutcome
import app.farma.android.sync.SyncRetry
import app.farma.android.sync.UpdateCheck
import app.farma.android.sync.UpdateChecker
import app.farma.android.sync.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the single screen and the sheets render. */
data class AppState(
    val loaded: Boolean = false,
    val profile: Profile? = null,
    val currentDate: String = "",
    val report: Report? = null,
    val persisted: Boolean = false,
    val dirty: Boolean = false,
    val pendingCount: Int = 0,
    /** Local validation errors for the report currently on screen. */
    val localErrors: List<String> = emptyList(),
    /** Errors the server returned when it rejected the current report as invalid. */
    val serverErrors: List<String> = emptyList(),
    /** Dirty reports (any date) that fail local validation. */
    val invalidDirtyCount: Int = 0,
    val syncing: Boolean = false,
    val setupBusy: Boolean = false,
    val setupError: String? = null,
    /** Set right after creating a farm so the screen can offer the new key to share. */
    val justCreatedKey: String? = null,
    val updateInfo: UpdateInfo? = null,
    val updateChecking: Boolean = false,
    val updateMessage: String? = null,
) {
    val currentErrors: List<String> get() = localErrors + serverErrors
    val canShare: Boolean get() = report != null && currentErrors.isEmpty()

    fun pillKind(): SyncPillKind = SyncStatus.kind(
        syncing = syncing,
        pending = pendingCount,
        lastAttemptKind = profile?.lastAttemptKind ?: "",
        invalidDirty = invalidDirtyCount,
        currentLocalErrors = localErrors.size,
        currentServerErrors = serverErrors.size,
    )

    fun pillLabel(): String = SyncStatus.label(pillKind(), pendingCount)
}

/**
 * Single source of truth for the v0.2 app. UI actions mutate the current report through here:
 * edits are saved to SQLite immediately and marked dirty, then a debounced sync pushes dirty
 * reports and pulls/merges the farm. Network work runs on the store's scope; all DB access is
 * small and synchronous through [FarmaRepository]'s process-wide lock, so state and DB stay
 * consistent even when a sync finishes while the user is editing.
 */
class FarmaStore(context: Context) {
    private val appContext = context.applicationContext
    private val repo = FarmaRepository(appContext)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var state by mutableStateOf(AppState())
        private set

    private val hostedUrl: String get() = FarmaUrls.normalize(BuildConfig.HOSTED_BASE_URL)

    private var started = false
    private var closed = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    /** Incremented when the farm session changes (start over / create / join) so stale work is ignored. */
    private var session = 0
    private var syncDebounceJob: Job? = null
    private var syncJob: Job? = null
    private var syncQueued = false

    // ---- lifecycle --------------------------------------------------------------------

    /** Loads the saved profile and today's report (or a seeded draft). Synchronous and tiny. */
    fun start() {
        if (started || closed) return
        started = true
        refreshFromDb()
        state = state.copy(loaded = true)
        registerNetworkCallback()
    }

    /**
     * When connectivity returns while the app is open, heal the "Offline · N waiting" state:
     * refresh from disk (a WorkManager retry may already have synced) and, if the last
     * attempt is still marked offline, sync now. WorkManager stays the retry path when the
     * app is not running.
     */
    private fun registerNetworkCallback() {
        try {
            val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        if (closed || state.profile == null) return@launch
                        refreshFromDb()
                        if (state.profile?.lastAttemptKind == "offline") syncNow()
                    }
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (_: Exception) {
            // Some restricted environments do not allow network callbacks; resume/manual retry still work.
        }
    }

    /** Called from Activity.onResume: refresh from disk, daily update check, sync. */
    fun onAppResume() {
        if (closed || !started) return
        if (repo.getProfile() == null) return
        refreshFromDb()
        maybeAutoCheckForUpdates()
        syncNow()
    }

    fun close() {
        if (closed) return
        closed = true
        session++
        try {
            networkCallback?.let { callback ->
                (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                    ?.unregisterNetworkCallback(callback)
            }
        } catch (_: Exception) {
            // Already unregistered.
        }
        networkCallback = null
        syncDebounceJob?.cancel()
        syncJob?.cancel()
        scope.cancel()
        repo.close()
    }

    // ---- state helpers ----------------------------------------------------------------

    private fun nowMs(): Long = System.currentTimeMillis()

    private fun readDate(date: String, profile: Profile): Pair<Report, Boolean> {
        val row = repo.getReport(date)
        if (row != null) return row.report to true
        val previous = repo.latestBefore(date)?.report
        return ReportSeeder.seed(date, previous, profile.farmName, profile.reporterName, nowMs()) to false
    }

    private fun derive(s: AppState): AppState {
        val profile = s.profile ?: return s.copy(
            pendingCount = 0,
            persisted = false,
            dirty = false,
            localErrors = emptyList(),
            serverErrors = emptyList(),
            invalidDirtyCount = 0,
        )
        val today = Dates.today()
        val local = s.report?.let { ReportValidator.validate(it, today) } ?: emptyList()
        val row = if (s.currentDate.isNotEmpty()) repo.getReport(s.currentDate) else null
        val dirtyRows = repo.dirtyReports()
        return s.copy(
            pendingCount = dirtyRows.size,
            persisted = row != null,
            dirty = row?.dirty ?: false,
            localErrors = local,
            serverErrors = row?.error ?: emptyList(),
            invalidDirtyCount = dirtyRows.count { ReportValidator.validate(it.report, today).isNotEmpty() },
        )
    }

    private fun refreshFromDb(syncing: Boolean? = null) {
        val profile = repo.getProfile()
        val previous = state
        if (profile == null) {
            state = AppState(
                loaded = previous.loaded,
                syncing = false,
                updateInfo = previous.updateInfo,
                updateChecking = previous.updateChecking,
                updateMessage = previous.updateMessage,
            )
            return
        }
        val date = previous.currentDate.ifBlank { Dates.todayIso() }
        val (report, persisted) = readDate(date, profile)
        state = derive(
            previous.copy(
                profile = profile,
                currentDate = date,
                report = report,
                persisted = persisted,
                syncing = syncing ?: previous.syncing,
            )
        )
    }

    fun toast(message: String) {
        Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
    }

    // ---- date navigation --------------------------------------------------------------

    fun selectDate(iso: String) {
        val profile = state.profile ?: return
        val today = Dates.todayIso()
        val earliest = Dates.MIN_DATE.toString()
        // No future dates, and no dates the contract would reject (before 2000-01-01).
        if (!Dates.isReal(iso) || iso > today || iso < earliest) return
        if (iso == state.currentDate) return
        val (report, persisted) = readDate(iso, profile)
        state = derive(state.copy(currentDate = iso, report = report, persisted = persisted))
        // A new day's draft may have local errors (rare); errors are recomputed by derive().
    }

    fun previousDate() {
        val current = state.currentDate
        if (!Dates.isReal(current)) return
        selectDate(Dates.addDays(current, -1))
    }

    /** Never navigates into the future. */
    fun nextDate() {
        val current = state.currentDate
        if (!Dates.isReal(current)) return
        val next = Dates.addDays(current, 1)
        if (next <= Dates.todayIso()) selectDate(next)
    }

    fun goToToday() {
        selectDate(Dates.todayIso())
    }

    // ---- editing ----------------------------------------------------------------------

    /**
     * Applies a content change to the current report: trims nothing by itself, bumps the
     * client timestamp monotonically, saves the row dirty immediately, then schedules a
     * debounced sync. On today's report the profile's farm/reporter names are kept current.
     */
    private fun editCurrent(transform: (Report) -> Report): Report? {
        val profile = state.profile ?: return null
        val current = state.report ?: return null
        val transformed = transform(current)
        if (transformed == current) return current
        val today = Dates.todayIso()
        val identified = if (state.currentDate == today) {
            transformed.copy(farmName = profile.farmName, reporterName = profile.reporterName)
        } else {
            transformed
        }
        val next = identified.copy(updatedAt = ReportMerge.nextUpdatedAt(current.updatedAt, nowMs()))
        repo.upsertLocalDirty(next)
        state = derive(state.copy(report = next, persisted = true, dirty = true))
        requestSyncDebounced()
        return next
    }

    // ---- species counts ---------------------------------------------------------------

    fun changeSpeciesCount(index: Int, delta: Int) {
        val row = state.report?.livestock?.getOrNull(index) ?: return
        val next = (row.count + delta).coerceIn(0, MAX_COUNT)
        if (next == row.count) return
        editCurrent { report ->
            report.copy(livestock = report.livestock.mapIndexed { i, item ->
                if (i == index) item.copy(count = next) else item
            })
        }
    }

    /** Returns an error message for the value dialog, or null when applied. */
    fun setSpeciesCountFromInput(index: Int, raw: String): String? {
        val value = when (val parsed = InputRules.parseCount(raw)) {
            is CountParse.Error -> return parsed.message
            is CountParse.Ok -> parsed.value
        }
        val row = state.report?.livestock?.getOrNull(index) ?: return "That species row is no longer on the list."
        if (row.count == value) return null
        editCurrent { report ->
            report.copy(livestock = report.livestock.mapIndexed { i, item ->
                if (i == index) item.copy(count = value) else item
            })
        }
        return null
    }

    // ---- today's changes --------------------------------------------------------------

    fun changeEvent(kind: EventKind, delta: Int) {
        val events = state.report?.events ?: return
        val next = (events.get(kind) + delta).coerceIn(0, MAX_COUNT)
        if (next == events.get(kind)) return
        editCurrent { it.copy(events = it.events.with(kind, next)) }
    }

    fun setEventFromInput(kind: EventKind, raw: String): String? {
        val value = when (val parsed = InputRules.parseCount(raw)) {
            is CountParse.Error -> return parsed.message
            is CountParse.Ok -> parsed.value
        }
        val events = state.report?.events ?: return "No report is open."
        if (events.get(kind) == value) return null
        editCurrent { it.copy(events = it.events.with(kind, value)) }
        return null
    }

    // ---- feed -------------------------------------------------------------------------

    /** Left + adds one bag; Left − is a stock correction (never below zero). */
    fun changeFeedLeft(index: Int, add: Boolean) {
        val row = state.report?.feeds?.getOrNull(index) ?: return
        val next = if (add) FeedMath.addLeft(row.balance) else FeedMath.removeLeft(row.balance)
        if (next == row.balance) return
        editCurrent { report ->
            report.copy(feeds = report.feeds.mapIndexed { i, item ->
                if (i == index) item.copy(balance = next) else item
            })
        }
    }

    /**
     * Used + records 0.5 bag: lowers Left by the same delta, or refuses (and says so) when
     * Left cannot cover it. Used − undoes a use and gives the delta back to Left.
     */
    fun changeFeedUsed(index: Int, add: Boolean) {
        val row = state.report?.feeds?.getOrNull(index) ?: return
        val update = if (add) FeedMath.recordUse(row.balance, row.usedToday) else FeedMath.undoUse(row.balance, row.usedToday)
        when (update) {
            is FeedUpdate.Error -> toast(update.message)
            is FeedUpdate.Ok -> applyFeedUpdate(index, update)
        }
    }

    fun setFeedLeftFromInput(index: Int, raw: String): String? {
        val value = when (val parsed = InputRules.parseQty(raw)) {
            is QtyParse.Error -> return parsed.message
            is QtyParse.Ok -> parsed.value
        }
        val row = state.report?.feeds?.getOrNull(index) ?: return "That feed row is no longer on the list."
        return applyFeedUpdate(index, FeedMath.setLeft(row.usedToday, value))
    }

    fun setFeedUsedFromInput(index: Int, raw: String): String? {
        val value = when (val parsed = InputRules.parseQty(raw)) {
            is QtyParse.Error -> return parsed.message
            is QtyParse.Ok -> parsed.value
        }
        val row = state.report?.feeds?.getOrNull(index) ?: return "That feed row is no longer on the list."
        return applyFeedUpdate(index, FeedMath.setUsed(row.balance, row.usedToday, value))
    }

    private fun applyFeedUpdate(index: Int, update: FeedUpdate): String? {
        when (update) {
            is FeedUpdate.Error -> return update.message
            is FeedUpdate.Ok -> {
                val row = state.report?.feeds?.getOrNull(index) ?: return "That feed row is no longer on the list."
                if (row.balance == update.balance && row.usedToday == update.used) return null
                editCurrent { report ->
                    report.copy(feeds = report.feeds.mapIndexed { i, item ->
                        if (i == index) item.copy(balance = update.balance, usedToday = update.used) else item
                    })
                }
                return null
            }
        }
    }

    // ---- edit list (species + feed rows) ----------------------------------------------

    fun addSpecies(raw: String): String? {
        val current = state.report ?: return "No report is open."
        val name = raw.trim()
        if (name.isEmpty()) return "Enter a species name."
        if (name.length > MAX_SPECIES_LEN) return "Species names can be up to $MAX_SPECIES_LEN characters."
        if (current.livestock.any { it.species.trim().equals(name, ignoreCase = true) }) {
            return "\"$name\" is already on the list."
        }
        if (current.livestock.size >= MAX_LIVESTOCK_ROWS) return "You can list up to $MAX_LIVESTOCK_ROWS species."
        editCurrent { it.copy(livestock = it.livestock + LivestockRow(name, 0)) }
        return null
    }

    fun removeSpecies(index: Int): String? {
        val current = state.report ?: return "No report is open."
        if (index !in current.livestock.indices) return null
        if (current.livestock.size <= 1) return "Keep at least one species on the list."
        editCurrent { it.copy(livestock = it.livestock.filterIndexed { i, _ -> i != index }) }
        return null
    }

    fun addFeed(raw: String): String? {
        val current = state.report ?: return "No report is open."
        val name = raw.trim()
        if (name.isEmpty()) return "Enter a feed name."
        if (name.length > MAX_FEED_NAME_LEN) return "Feed names can be up to $MAX_FEED_NAME_LEN characters."
        if (current.feeds.any { it.name.trim().equals(name, ignoreCase = true) }) {
            return "\"$name\" is already on the list."
        }
        if (current.feeds.size >= MAX_FEED_ROWS) return "You can list up to $MAX_FEED_ROWS feeds."
        editCurrent { it.copy(feeds = it.feeds + FeedRow(name, 0.0, 0.0)) }
        return null
    }

    fun removeFeed(index: Int): String? {
        val current = state.report ?: return "No report is open."
        if (index !in current.feeds.indices) return null
        if (current.feeds.size <= 1) return "Keep at least one feed on the list."
        editCurrent { it.copy(feeds = it.feeds.filterIndexed { i, _ -> i != index }) }
        return null
    }

    // ---- sharing / copying ------------------------------------------------------------

    /**
     * Validates the live report, persists it if it is still a first-time draft (so a report
     * that is only copied or shared also reaches the team), and returns the exact text to
     * share. Returns null — and shows the errors — when the report must not leave the phone.
     */
    fun prepareReportForSharing(): String? {
        val profile = state.profile ?: return null
        val current = state.report ?: return null

        if (ReportValidator.validate(current, Dates.today()).isNotEmpty()) {
            state = derive(state)
            toast("Fix the highlighted report errors before sharing.")
            return null
        }
        if (state.serverErrors.isNotEmpty()) {
            state = derive(state)
            toast("The server rejected this report. Fix the errors shown before sharing.")
            return null
        }

        var ready = current
        if (!state.persisted) {
            val today = Dates.todayIso()
            val identified = if (state.currentDate == today) {
                current.copy(farmName = profile.farmName, reporterName = profile.reporterName)
            } else {
                current
            }
            val next = identified.copy(updatedAt = ReportMerge.nextUpdatedAt(current.updatedAt, nowMs()))
            repo.upsertLocalDirty(next)
            state = derive(state.copy(report = next, persisted = true, dirty = true))
            requestSyncDebounced()
            ready = next
        } else {
            state = derive(state)
        }
        return ReportFormatter.format(ready)
    }

    fun inviteText(): String {
        val key = state.profile?.farmKey ?: return ""
        return Invite.text(key)
    }

    // ---- setup: start a new farm / join with a key ------------------------------------

    fun clearSetupError() {
        if (!state.setupBusy && state.setupError != null) state = state.copy(setupError = null)
    }

    /**
     * Generates a farm key with SecureRandom, saves the profile and today's seeded report
     * (dirty), then syncs immediately. Works offline: the seeded report stays queued and the
     * first accepted save auto-provisions the farm on the server so teammates can join.
     */
    fun startNewFarm(farmNameRaw: String, yourNameRaw: String, serverRaw: String) {
        if (state.setupBusy || state.profile != null) return
        val farmName = farmNameRaw.trim()
        val yourName = yourNameRaw.trim()
        if (farmName.isEmpty()) {
            state = state.copy(setupError = "Enter a farm name.")
            return
        }
        if (farmName.length > MAX_FARM_NAME_LEN) {
            state = state.copy(setupError = "Farm name can be up to $MAX_FARM_NAME_LEN characters.")
            return
        }
        if (yourName.length > MAX_REPORTER_NAME_LEN) {
            state = state.copy(setupError = "Your name can be up to $MAX_REPORTER_NAME_LEN characters.")
            return
        }
        FarmaUrls.validateServer(serverRaw)?.let {
            state = state.copy(setupError = it)
            return
        }
        val target = if (serverRaw.trim().isEmpty()) hostedUrl else FarmaUrls.normalize(serverRaw)
        val now = nowMs()
        val today = Dates.todayIso()
        val key = FarmKey.generate()
        val profile = Profile(
            farmKey = key,
            farmName = farmName,
            reporterName = yourName,
            serverUrl = target,
            joinedAt = now,
            lastSyncMs = null,
            lastAttemptKind = "",
            lastAttemptMessage = "",
        )
        val seeded = ReportSeeder.blank(today, farmName, yourName, now)
        repo.createFarm(profile, seeded)
        session++
        syncDebounceJob?.cancel()
        syncDebounceJob = null
        syncQueued = false
        SyncRetry.cancel(appContext)
        val (current, persisted) = readDate(today, profile)
        state = derive(
            AppState(
                loaded = true,
                profile = profile,
                currentDate = today,
                report = current,
                persisted = persisted,
                syncing = false,
                justCreatedKey = key,
                updateInfo = state.updateInfo,
                updateChecking = state.updateChecking,
                updateMessage = state.updateMessage,
            )
        )
        maybeAutoCheckForUpdates()
        launchSync()
    }

    /**
     * Joins an existing farm: validates the key format locally, calls `daily_report_pull`,
     * joins only when the farm is found, saves the pulled reports clean, then opens today
     * (the server's report if present, otherwise a draft seeded from the latest earlier one).
     */
    fun joinFarm(keyRaw: String, yourNameRaw: String, serverRaw: String) {
        if (state.setupBusy || state.profile != null) return
        val key = FarmKey.normalizeValid(keyRaw)
        if (key == null) {
            state = state.copy(
                setupError = "That farm key doesn't look right. It should look like FRM-XXXX-XXXX-XXXX."
            )
            return
        }
        val yourName = yourNameRaw.trim()
        if (yourName.length > MAX_REPORTER_NAME_LEN) {
            state = state.copy(setupError = "Your name can be up to $MAX_REPORTER_NAME_LEN characters.")
            return
        }
        FarmaUrls.validateServer(serverRaw)?.let {
            state = state.copy(setupError = it)
            return
        }
        val target = if (serverRaw.trim().isEmpty()) hostedUrl else FarmaUrls.normalize(serverRaw)
        val mySession = ++session
        syncDebounceJob?.cancel()
        syncDebounceJob = null
        syncJob?.cancel()
        syncJob = null
        syncQueued = false
        state = state.copy(setupBusy = true, setupError = null)

        scope.launch {
            val result: SetupOutcome = withContext(Dispatchers.IO) {
                try {
                    when (val pull = FarmaApi(target).pull(key)) {
                        is PullResult.Found -> SetupOutcome.Found(pull)
                        is PullResult.NotFound -> SetupOutcome.NotFound
                    }
                } catch (e: NetworkException) {
                    SetupOutcome.Error("Could not reach $target. Check your internet connection and try again.")
                } catch (e: ApiException) {
                    SetupOutcome.Error(e.message ?: "The server could not complete the request. Try again.")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    SetupOutcome.Error("Could not join right now. Check your connection and try again.")
                }
            }
            if (closed || mySession != session) return@launch
            when (result) {
                is SetupOutcome.Error -> state = state.copy(setupBusy = false, setupError = result.message)
                SetupOutcome.NotFound -> state = state.copy(
                    setupBusy = false,
                    setupError = "No farm found for that key. Check the key with your team, or start a new farm.",
                )
                is SetupOutcome.Found -> {
                    val now = nowMs()
                    val pulled = result.pull
                    val farmName = pulled.farmName
                        .ifBlank { pulled.reports.lastOrNull()?.farmName.orEmpty() }
                        .trim()
                        .take(MAX_FARM_NAME_LEN)
                        .ifBlank { "Farma" }
                    val profile = Profile(
                        farmKey = key,
                        farmName = farmName,
                        reporterName = yourName,
                        serverUrl = target,
                        joinedAt = now,
                        lastSyncMs = now,
                        lastAttemptKind = "ok",
                        lastAttemptMessage = "",
                    )
                    withContext(Dispatchers.IO) { repo.saveJoin(profile, pulled.reports) }
                    if (closed || mySession != session) return@launch
                    SyncRetry.cancel(appContext)
                    val today = Dates.todayIso()
                    val (report, persisted) = readDate(today, profile)
                    state = derive(
                        AppState(
                            loaded = true,
                            profile = profile,
                            currentDate = today,
                            report = report,
                            persisted = persisted,
                            syncing = false,
                            setupBusy = false,
                            setupError = null,
                            updateInfo = state.updateInfo,
                            updateChecking = state.updateChecking,
                            updateMessage = state.updateMessage,
                        )
                    )
                    maybeAutoCheckForUpdates()
                }
            }
        }
    }

    /** Guarded "Start over": clears local profile + reports. Server data is untouched. */
    fun startOver() {
        session++
        syncDebounceJob?.cancel()
        syncDebounceJob = null
        syncJob?.cancel()
        syncJob = null
        syncQueued = false
        SyncRetry.cancel(appContext)
        repo.clearAll()
        state = AppState(loaded = true)
    }

    fun dismissFarmCreated() {
        if (state.justCreatedKey != null) state = state.copy(justCreatedKey = null)
    }

    // ---- sync -------------------------------------------------------------------------

    /** Manual sync (pill or Settings "Sync now"); queues one more run if a sync is in flight. */
    fun syncNow() {
        if (state.profile == null) return
        syncDebounceJob?.cancel()
        syncDebounceJob = null
        launchSync()
    }

    private fun requestSyncDebounced(delayMs: Long = 900) {
        if (state.profile == null) return
        syncDebounceJob?.cancel()
        syncDebounceJob = scope.launch {
            delay(delayMs)
            syncDebounceJob = null
            launchSync()
        }
    }

    private fun launchSync() {
        if (closed || state.profile == null) return
        if (state.syncing) {
            syncQueued = true
            return
        }
        val mySession = session
        syncJob = scope.launch {
            state = state.copy(syncing = true)
            val outcome: SyncOutcome = try {
                withContext(Dispatchers.IO) { ReportSync(repo).sync() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                if (mySession == session) {
                    withContext(Dispatchers.IO) {
                        repo.recordAttempt(SyncKind.ERROR, "Sync failed. Tap to retry.")
                    }
                }
                SyncOutcome(
                    kind = SyncKind.ERROR,
                    message = "Sync failed. Tap to retry.",
                    pending = withContext(Dispatchers.IO) { repo.dirtyCount() },
                )
            }
            if (closed || mySession != session) return@launch
            refreshFromDb(syncing = false)

            // Offline or transient failure -> let WorkManager retry once a network is available.
            if (outcome.kind == SyncKind.OFFLINE || (outcome.kind == SyncKind.ERROR && outcome.transientFailures > 0)) {
                SyncRetry.enqueue(appContext)
            } else {
                SyncRetry.cancel(appContext)
            }

            // Edits made while the request was in flight (or an edit-triggered run that queued
            // up) may leave valid dirty reports behind: run once more shortly.
            val blocked = outcome.localInvalid + outcome.serverRejected + outcome.transientFailures
            val queued = syncQueued
            syncQueued = false
            if (outcome.kind != SyncKind.OFFLINE && (queued || outcome.pending > blocked)) {
                requestSyncDebounced(if (queued) 150 else 600)
            }
        }
    }

    // ---- settings: farm details, server, single-use state ------------------------------

    /**
     * Saves farm name / your name to the profile. Today's report is updated to the new
     * identity and marked dirty (so the next sync carries it); past reports keep their
     * historical names. A brand-new day's draft picks the names up from the profile.
     */
    fun saveProfileDetails(farmNameRaw: String, reporterNameRaw: String): String? {
        val profile = state.profile ?: return "No farm is loaded."
        val farmName = farmNameRaw.trim()
        val reporterName = reporterNameRaw.trim()
        if (farmName.isEmpty()) return "Enter a farm name."
        if (farmName.length > MAX_FARM_NAME_LEN) return "Farm name can be up to $MAX_FARM_NAME_LEN characters."
        if (reporterName.length > MAX_REPORTER_NAME_LEN) return "Your name can be up to $MAX_REPORTER_NAME_LEN characters."
        if (farmName == profile.farmName && reporterName == profile.reporterName) return null

        repo.saveProfileIdentity(farmName, reporterName)
        val updatedProfile = profile.copy(farmName = farmName, reporterName = reporterName)

        val today = Dates.todayIso()
        var todayChanged = false
        val todayRow = repo.getReport(today)
        if (todayRow != null) {
            val old = todayRow.report
            if (old.farmName != farmName || old.reporterName != reporterName) {
                val next = old.copy(
                    farmName = farmName,
                    reporterName = reporterName,
                    updatedAt = ReportMerge.nextUpdatedAt(old.updatedAt, nowMs()),
                )
                repo.upsertLocalDirty(next)
                todayChanged = true
            }
        }

        if (state.currentDate == today) {
            val (report, persisted) = readDate(today, updatedProfile)
            state = derive(state.copy(profile = updatedProfile, report = report, persisted = persisted))
        } else {
            state = derive(state.copy(profile = updatedProfile))
        }
        if (todayChanged) requestSyncDebounced(500)
        return null
    }

    /**
     * Self-hosted override. Saves the effective server URL; if it changed, every local report
     * is marked dirty (keeping its client timestamp) so the first save provisions the farm on
     * the new server and the pull merges any newer server versions. A blank value resets to
     * the hosted server. Sync metadata is reset because the old "last sync" was elsewhere.
     */
    fun changeServer(raw: String): String? {
        val profile = state.profile ?: return "No farm is loaded."
        FarmaUrls.validateServer(raw)?.let { return it }
        val target = if (raw.trim().isEmpty()) hostedUrl else FarmaUrls.normalize(raw)
        if (target == profile.serverUrl) return null
        val updated = profile.copy(serverUrl = target)
        repo.changeServer(updated)
        state = state.copy(profile = repo.getProfile() ?: updated)
        refreshFromDb()
        requestSyncDebounced(250)
        return null
    }

    // ---- updates ----------------------------------------------------------------------

    fun updateManifestUrl(): String = prefs.getString(KEY_UPDATE_MANIFEST, "").orEmpty()

    fun saveUpdateManifest(raw: String): String? {
        val trimmed = raw.trim()
        FarmaUrls.validateManifest(trimmed)?.let { return it }
        prefs.edit().apply {
            if (trimmed.isEmpty()) remove(KEY_UPDATE_MANIFEST) else putString(KEY_UPDATE_MANIFEST, trimmed)
        }.apply()
        return null
    }

    /** Manual "Check for updates" in Settings. */
    fun checkForUpdates() {
        if (state.updateChecking) return
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, nowMs()).apply()
        launchUpdateCheck(manual = true)
    }

    /** Automatic check at most once per 24 hours (when a farm is open). */
    private fun maybeAutoCheckForUpdates() {
        val now = nowMs()
        val last = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        if (last > 0 && now - last < DAY_MS && now >= last) return
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, now).apply()
        launchUpdateCheck(manual = false)
    }

    private fun launchUpdateCheck(manual: Boolean) {
        if (state.updateChecking) return
        val mySession = session
        state = state.copy(
            updateChecking = true,
            updateMessage = if (manual) "Checking for updates…" else state.updateMessage,
        )
        scope.launch {
            val serverUrl = state.profile?.serverUrl
            val manifest = updateManifestUrl()
            val check = withContext(Dispatchers.IO) {
                try {
                    UpdateChecker.check(serverUrl = serverUrl, manifestOverride = manifest)
                } catch (_: Exception) {
                    UpdateCheck(null, "Could not check for updates right now. Try again later.")
                }
            }
            if (closed || mySession != session) return@launch
            val found = check.update
            state = state.copy(
                updateChecking = false,
                updateInfo = found ?: state.updateInfo,
                updateMessage = when {
                    found != null -> null
                    manual -> check.message
                    else -> state.updateMessage
                },
            )
        }
    }

    fun dismissUpdate() {
        if (state.updateInfo != null) state = state.copy(updateInfo = null)
    }

    private sealed interface SetupOutcome {
        data class Found(val pull: PullResult.Found) : SetupOutcome
        data object NotFound : SetupOutcome
        data class Error(val message: String) : SetupOutcome
    }

    companion object {
        private const val PREFS_NAME = "farma_prefs"
        private const val KEY_UPDATE_MANIFEST = "update_manifest_url"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_ms"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
