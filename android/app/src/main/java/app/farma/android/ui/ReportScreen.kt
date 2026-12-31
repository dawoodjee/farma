package app.farma.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.AppState
import app.farma.android.FarmaStore
import app.farma.android.data.EventKind
import app.farma.android.data.FeedRow
import app.farma.android.data.MAX_COUNT
import app.farma.android.domain.Dates
import app.farma.android.domain.FeedMath
import app.farma.android.domain.Invite
import app.farma.android.domain.Numbers
import app.farma.android.domain.ReportFormatter

/** Which number the "tap to type" dialog is editing. */
private sealed interface EditTarget {
    data class Species(val index: Int) : EditTarget
    data class Event(val kind: EventKind) : EditTarget
    data class FeedLeft(val index: Int) : EditTarget
    data class FeedUsed(val index: Int) : EditTarget
}

private data class DialogSpec(
    val title: String,
    val initial: String,
    val allowDecimal: Boolean,
    val onCommit: (String) -> String?,
)

/**
 * The one and only feature page: header, date navigation, livestock counts, today's changes,
 * feed balances with usage, edit-list button, share/copy, and the live report preview.
 */
@Composable
fun ReportScreen(
    store: FarmaStore,
    state: AppState,
    onOpenSettings: () -> Unit,
    onOpenEditList: () -> Unit,
) {
    val context = LocalContext.current
    val profile = state.profile ?: return
    val report = state.report ?: return
    val today = Dates.todayIso()
    val todayDate = Dates.today()
    val date = state.currentDate
    var editTarget by remember { mutableStateOf<EditTarget?>(null) }

    // A dialog belongs to the date it was opened on; navigation cannot happen behind it, but
    // resetting keeps state clean if the screen ever recomposes with a new date.
    LaunchedEffect(date) { editTarget = null }

    Column(
        Modifier
            .fillMaxSize()
            .background(FarmaColors.Page)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        // ---- header: wordmark, sync pill, settings gear -------------------------------
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 2.dp, top = 6.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(fontSize = 25)
            Box(
                Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                SyncPill(state = state) { store.syncNow() }
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(46.dp)) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = FarmaColors.Ink,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // ---- date navigation (never into the future) ----------------------------------
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { store.previousDate() }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous day", tint = FarmaColors.Ink)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        enabled = date != today,
                        role = Role.Button,
                        onClickLabel = "Go to today",
                        onClick = { store.goToToday() },
                    )
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = Dates.display(date),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = FarmaColors.Ink,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = Dates.caption(date, todayDate),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (date == today) FarmaColors.GreenDark else FarmaColors.Quiet,
                    )
                    if (date != today) {
                        Spacer(Modifier.width(5.dp))
                        Text("· tap for today", fontSize = 11.sp, color = FarmaColors.Faint)
                    }
                }
            }
            IconButton(
                onClick = { store.nextDate() },
                enabled = date < today,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = "Next day",
                    tint = if (date < today) FarmaColors.Ink else FarmaColors.Faint,
                )
            }
        }

        // ---- scrollable page ----------------------------------------------------------
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "Tap any number to type it · edits save on this phone",
                fontSize = 11.5.sp,
                color = FarmaColors.Faint,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 10.dp),
            )

            // New-farm key banner: make it easy to invite the team right away.
            state.justCreatedKey?.let { key ->
                FarmCreatedBanner(
                    farmKey = key,
                    onCopy = {
                        if (ShareUtils.copyText(context, "Farma farm key", key)) store.toast("Farm key copied")
                        else store.toast("Could not copy the key.")
                    },
                    onShare = {
                        if (!ShareUtils.shareText(context, Invite.text(key), "Join our Farma daily report")) {
                            store.toast("No app is available to share the invite.")
                        }
                    },
                    onDismiss = store::dismissFarmCreated,
                )
                Spacer(Modifier.height(10.dp))
            }

            // Transient sync/server problem (validation problems have their own banner below).
            val lastKind = state.profile?.lastAttemptKind ?: ""
            if (lastKind == "error" && state.currentErrors.isEmpty()) {
                InfoBanner(
                    text = state.profile?.lastAttemptMessage?.ifBlank { "Sync failed. Tap to retry." }
                        ?: "Sync failed. Tap to retry.",
                    tone = BannerTone.ERROR,
                    title = "Sync error",
                    action = {
                        TextButton(onClick = { store.syncNow() }) {
                            Text("Retry", color = FarmaColors.Red, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    },
                )
                Spacer(Modifier.height(10.dp))
            }

            // ---- LIVESTOCK COUNT -----------------------------------------------------
            SectionCard(title = "LIVESTOCK COUNT") {
                report.livestock.forEachIndexed { index, row ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = FarmaColors.Line,
                            modifier = Modifier.padding(vertical = 5.dp),
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.species,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FarmaColors.Ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 6.dp),
                        )
                        Stepper(
                            value = row.count.toString(),
                            onDecrement = { store.changeSpeciesCount(index, -1) },
                            onIncrement = { store.changeSpeciesCount(index, +1) },
                            onTapValue = { editTarget = EditTarget.Species(index) },
                            decrementEnabled = row.count > 0,
                            incrementEnabled = row.count < MAX_COUNT,
                            decrementDescription = "Decrease ${row.species} count",
                            incrementDescription = "Increase ${row.species} count",
                            valueDescription = "${row.species} count ${row.count}. Tap to type a new count.",
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---- TODAY'S CHANGES -----------------------------------------------------
            SectionCard(title = "TODAY'S CHANGES") {
                EventKind.entries.forEachIndexed { index, kind ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = FarmaColors.Line,
                            modifier = Modifier.padding(vertical = 5.dp),
                        )
                    }
                    val value = report.events.get(kind)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = kind.label,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FarmaColors.Ink,
                            modifier = Modifier.weight(1f),
                        )
                        Stepper(
                            value = value.toString(),
                            onDecrement = { store.changeEvent(kind, -1) },
                            onIncrement = { store.changeEvent(kind, +1) },
                            onTapValue = { editTarget = EditTarget.Event(kind) },
                            decrementEnabled = value > 0,
                            incrementEnabled = value < MAX_COUNT,
                            decrementDescription = "Decrease ${kind.label}",
                            incrementDescription = "Increase ${kind.label}",
                            valueDescription = "${kind.label} ${value}. Tap to type a new value.",
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---- FEED ----------------------------------------------------------------
            SectionCard(title = "FEED", caption = "bags · used steps 0.5") {
                report.feeds.forEachIndexed { index, row ->
                    if (index > 0) {
                        HorizontalDivider(
                            color = FarmaColors.Line,
                            modifier = Modifier.padding(vertical = 9.dp),
                        )
                    }
                    FeedEditorRow(
                        index = index,
                        row = row,
                        store = store,
                        onEditLeft = { editTarget = EditTarget.FeedLeft(index) },
                        onEditUsed = { editTarget = EditTarget.FeedUsed(index) },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenEditList,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FarmaColors.Line),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = FarmaColors.Surface,
                    contentColor = FarmaColors.Ink,
                ),
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("Edit list", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(16.dp))

            // ---- validation banner (errors block sharing/syncing) ----------------------
            if (state.currentErrors.isNotEmpty()) {
                ErrorListBanner(
                    title = if (state.serverErrors.isNotEmpty()) {
                        "The server rejected this report — fix it before sharing"
                    } else {
                        "This report can't be shared yet"
                    },
                    errors = state.currentErrors,
                )
                Spacer(Modifier.height(10.dp))
            }

            // ---- share / copy, placed ABOVE the preview --------------------------------
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        val text = store.prepareReportForSharing() ?: return@Button
                        if (!ShareUtils.shareToWhatsApp(context, text, "Farma daily report")) {
                            store.toast("No app is available to share the report.")
                        }
                    },
                    enabled = state.canShare,
                    modifier = Modifier
                        .weight(1.45f)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FarmaColors.Green,
                        contentColor = Color.White,
                        disabledContainerColor = FarmaColors.Card,
                        disabledContentColor = FarmaColors.Faint,
                    ),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Share on WhatsApp",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = {
                        val text = store.prepareReportForSharing() ?: return@OutlinedButton
                        if (ShareUtils.copyText(context, "Farma daily report", text)) {
                            store.toast("Report copied")
                        } else {
                            store.toast("Could not copy the report.")
                        }
                    },
                    enabled = state.canShare,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, FarmaColors.Line),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = FarmaColors.Surface,
                        contentColor = FarmaColors.Ink,
                        disabledContainerColor = FarmaColors.Card,
                        disabledContentColor = FarmaColors.Faint,
                    ),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (!state.canShare) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Fix the report errors above, then share.",
                    fontSize = 12.sp,
                    color = FarmaColors.Quiet,
                )
            }

            Spacer(Modifier.height(14.dp))

            // ---- live preview ---------------------------------------------------------
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(FarmaColors.Surface)
                    .border(1.dp, FarmaColors.Line, RoundedCornerShape(22.dp))
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "DAILY REPORT",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.0.sp,
                        color = FarmaColors.GreenDark,
                        modifier = Modifier.weight(1f),
                    )
                    PillTag("WhatsApp-ready")
                }
                Spacer(Modifier.height(10.dp))
                SelectionContainer {
                    Text(
                        text = ReportFormatter.format(report),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.5.sp,
                        color = FarmaColors.Ink,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Saved on this phone · syncs to ${serverHost(profile.serverUrl)}",
                fontSize = 11.5.sp,
                color = FarmaColors.Faint,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(28.dp))
        }
    }

    // ---- "tap to type" dialog ---------------------------------------------------------
    val target = editTarget
    if (target != null) {
        val spec: DialogSpec? = when (target) {
            is EditTarget.Species -> report.livestock.getOrNull(target.index)?.let { row ->
                DialogSpec(
                    title = "${row.species} count",
                    initial = row.count.toString(),
                    allowDecimal = false,
                    onCommit = { store.setSpeciesCountFromInput(target.index, it) },
                )
            }
            is EditTarget.Event -> DialogSpec(
                title = "${target.kind.label} today",
                initial = report.events.get(target.kind).toString(),
                allowDecimal = false,
                onCommit = { store.setEventFromInput(target.kind, it) },
            )
            is EditTarget.FeedLeft -> report.feeds.getOrNull(target.index)?.let { row ->
                DialogSpec(
                    title = "${row.name} — Left (bags)",
                    initial = Numbers.formatQty(row.balance),
                    allowDecimal = true,
                    onCommit = { store.setFeedLeftFromInput(target.index, it) },
                )
            }
            is EditTarget.FeedUsed -> report.feeds.getOrNull(target.index)?.let { row ->
                DialogSpec(
                    title = "${row.name} — Used today (bags)",
                    initial = Numbers.formatQty(row.usedToday),
                    allowDecimal = true,
                    onCommit = { store.setFeedUsedFromInput(target.index, it) },
                )
            }
        }
        if (spec != null) {
            EditNumberDialog(
                title = spec.title,
                initial = spec.initial,
                allowDecimal = spec.allowDecimal,
                onDismiss = { editTarget = null },
                onCommit = spec.onCommit,
            )
        }
    }
}

@Composable
private fun FeedEditorRow(
    index: Int,
    row: FeedRow,
    store: FarmaStore,
    onEditLeft: () -> Unit,
    onEditUsed: () -> Unit,
) {
    val canRecordUse = FeedMath.canRecordUse(row.balance)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = FarmaColors.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PillTag("bags")
        }
        Spacer(Modifier.height(3.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Left", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                Spacer(Modifier.width(5.dp))
                Text("bags", fontSize = 11.sp, color = FarmaColors.Faint)
            }
            Stepper(
                value = Numbers.formatQty(row.balance),
                onDecrement = { store.changeFeedLeft(index, add = false) },
                onIncrement = { store.changeFeedLeft(index, add = true) },
                onTapValue = onEditLeft,
                decrementEnabled = row.balance > 0.0,
                incrementEnabled = row.balance < FeedMath.MAX,
                decrementDescription = "Remove 1 bag from ${row.name} Left",
                incrementDescription = "Add 1 bag to ${row.name} Left",
                valueDescription = "${row.name} left ${Numbers.formatQty(row.balance)} bags. Tap to type a new balance.",
            )
        }
        Spacer(Modifier.height(2.dp))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Used today", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = FarmaColors.Ink)
                Spacer(Modifier.width(5.dp))
                Text("bags", fontSize = 11.sp, color = FarmaColors.Faint)
            }
            Stepper(
                value = Numbers.formatQty(row.usedToday),
                onDecrement = { store.changeFeedUsed(index, add = false) },
                onIncrement = { store.changeFeedUsed(index, add = true) },
                onTapValue = onEditUsed,
                decrementEnabled = row.usedToday >= FeedMath.USED_STEP,
                incrementEnabled = canRecordUse,
                decrementDescription = "Undo 0.5 bag of ${row.name} used today",
                incrementDescription = "Record 0.5 bag of ${row.name} used today",
                valueDescription = "${row.name} used today ${Numbers.formatQty(row.usedToday)} bags. Tap to type a new amount.",
            )
        }
        if (!canRecordUse) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Info,
                    contentDescription = null,
                    tint = FarmaColors.Amber,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (row.balance <= 0.0) {
                        "Add feed first to record use."
                    } else {
                        "Only ${Numbers.formatQty(row.balance)} bag left — add feed first."
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = FarmaColors.Amber,
                )
            }
        }
    }
}

@Composable
private fun FarmCreatedBanner(
    farmKey: String,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(FarmaColors.GreenMist)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Key,
                contentDescription = null,
                tint = FarmaColors.GreenDark,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "Farm created",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = FarmaColors.GreenDeep,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = FarmaColors.GreenDark,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        Text(
            text = "Share this key so your team can join. Anyone with it can view and edit your farm's reports.",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = FarmaColors.Quiet,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = farmKey,
            fontFamily = FontFamily.Monospace,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            color = FarmaColors.Ink,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onCopy,
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = FarmaColors.Surface,
                    contentColor = FarmaColors.GreenDark,
                ),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Copy key", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(
                onClick = onShare,
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = FarmaColors.Surface,
                    contentColor = FarmaColors.GreenDark,
                ),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Share invite", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
