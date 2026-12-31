package app.farma.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.farma.android.FarmaStore

/**
 * Root UI: first-run setup when there is no farm profile, otherwise the single daily-report
 * page. Settings, Edit list and the update dialog are sheets/dialogs over that page — there
 * are no tabs or other feature screens.
 */
@Composable
fun FarmaApp(store: FarmaStore) {
    val state = store.state
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showEditList by rememberSaveable { mutableStateOf(false) }
    val profile = state.profile

    // Starting over clears the profile; close any open sheet so the next farm starts clean.
    LaunchedEffect(profile == null) {
        if (profile == null) {
            showSettings = false
            showEditList = false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(FarmaColors.Page)
    ) {
        when {
            !state.loaded -> LoadingScreen()
            profile == null -> SetupScreen(store = store, state = state)
            else -> ReportScreen(
                store = store,
                state = state,
                onOpenSettings = { showSettings = true },
                onOpenEditList = { showEditList = true },
            )
        }
    }

    if (profile != null) {
        if (showSettings) SettingsSheet(store = store, state = state, onDismiss = { showSettings = false })
        if (showEditList) EditListSheet(store = store, state = state, onDismiss = { showEditList = false })
    }

    state.updateInfo?.let { info ->
        UpdateDialog(info = info, onDismiss = store::dismissUpdate)
    }
}

@Composable
private fun LoadingScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FarmaColors.Page)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Wordmark(fontSize = 32)
        Spacer(Modifier.height(18.dp))
        CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            color = FarmaColors.Green,
            strokeWidth = 3.dp,
        )
    }
}
