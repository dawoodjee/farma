package app.farma.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.farma.android.FarmaStore
import app.farma.android.data.Categories

@Composable
fun FarmaApp(store: FarmaStore) {
    if (!store.loaded) {
        Box(Modifier.fillMaxSize().background(FarmaColors.Page), contentAlignment = Alignment.Center) {
            FarmaWordmark()
        }
        return
    }
    val active = store.activeAccount
    var addingAccount by rememberSaveable { mutableStateOf(false) }

    if (active == null || addingAccount) {
        OnboardingScreen(
            store = store, canCancel = active != null,
            onCancel = { addingAccount = false },
            onFinished = { addingAccount = false }
        )
    } else {
        MainContent(store, onAddAccount = { addingAccount = true })
    }
    store.updateInfo?.let { info ->
        UpdateDialog(info = info, onDismiss = { store.dismissUpdate() })
    }
}

@Composable
private fun MainContent(store: FarmaStore, onAddAccount: () -> Unit) {
    var activeTab by rememberSaveable { mutableStateOf(MainTab.HOME.key) }
    var sub by rememberSaveable { mutableStateOf<String?>(null) }
    var subOrigin by rememberSaveable { mutableStateOf(MainTab.HOME.key) }
    var modal by remember { mutableStateOf<FarmaModal?>(null) }

    val currentSub = sub?.let { key -> SubScreen.entries.firstOrNull { it.name == key } }
    val selectedKey = if (currentSub != null) subOrigin else activeTab

    fun openSub(target: SubScreen, origin: String) {
        modal = null
        subOrigin = origin
        sub = target.name
    }

    fun selectTab(key: String) {
        modal = null
        sub = null
        activeTab = key
    }

    BackHandler(
        enabled = modal != null || currentSub != null || activeTab != MainTab.HOME.key
    ) {
        when {
            modal != null -> modal = null
            currentSub != null -> sub = null
            activeTab != MainTab.HOME.key -> activeTab = MainTab.HOME.key
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = FarmaColors.Page,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { FarmaBottomBar(selected = selectedKey, onSelect = ::selectTab) }
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            if (currentSub == null) {
                when (activeTab) {
                    MainTab.HERD.key -> HerdScreen(store, onOpenModal = { modal = it })
                    MainTab.FEED.key -> FeedScreen(store, onOpenModal = { modal = it })
                    MainTab.STOCK.key -> StockScreen(store, onOpenModal = { modal = it })
                    MainTab.MORE.key -> MoreScreen(
                        store,
                        onOpenSub = { target -> openSub(target, MainTab.MORE.key) },
                        onOpenAccount = { modal = FarmaModal.AccountSheet }
                    )
                    else -> HomeScreen(
                        store,
                        onOpenTab = { target -> selectTab(target.key) },
                        onOpenSub = { target -> openSub(target, MainTab.HOME.key) },
                        onOpenModal = { modal = it },
                        onOpenAccount = { modal = FarmaModal.AccountSheet }
                    )
                }
            } else {
                when (currentSub) {
                    SubScreen.CALENDAR -> CalendarScreen(
                        store, onBack = { sub = null }, onOpenModal = { modal = it },
                        onOpenHealth = { sub = SubScreen.HEALTH.name }
                    )
                    SubScreen.HEALTH -> HealthScreen(
                        store, onBack = { sub = null }, onOpenModal = { modal = it },
                        onAddMedicine = { modal = FarmaModal.ItemSheet(null, Categories.MEDICINE) }
                    )
                    SubScreen.SAMPLES -> SamplesScreen(store, onBack = { sub = null }, onOpenModal = { modal = it })
                    SubScreen.REPORTS -> ReportsScreen(store, onBack = { sub = null })
                    SubScreen.SETTINGS -> SettingsScreen(
                        store, onBack = { sub = null }, onOpenAccount = { modal = FarmaModal.AccountSheet }
                    )
                    null -> Unit
                }
            }
        }
    }

    when (val m = modal) {
        is FarmaModal.FeedNow -> FeedNowSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.CountEvent -> CountEventSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.Treatment -> TreatmentSheet(
            store, m, onDismiss = { modal = null },
            onAddMedicine = { modal = FarmaModal.ItemSheet(null, Categories.MEDICINE) }
        )
        FarmaModal.Sample -> SampleSheet(store, onDismiss = { modal = null })
        is FarmaModal.Mix -> MixSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.EditRation -> RationEditorSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.ItemSheet -> ItemSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.AddLivestock -> AddLivestockSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.OperationSchedule -> OperationScheduleSheet(store, m, onDismiss = { modal = null })
        is FarmaModal.OperationComplete -> OperationCompleteSheet(store, m, onDismiss = { modal = null })
        FarmaModal.AccountSheet -> AccountSheet(
            store,
            onDismiss = { modal = null },
            onSwitchAccount = { id ->
                modal = null
                store.switchAccount(id)
                sub = null
                subOrigin = MainTab.HOME.key
                activeTab = MainTab.HOME.key
            },
            onAddAccount = { modal = null; onAddAccount() },
            onOpenSettings = {
                modal = null
                subOrigin = activeTab
                sub = SubScreen.SETTINGS.name
            }
        )
        null -> Unit
    }
}
