package app.farma.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.AppState
import app.farma.android.FarmaStore
import app.farma.android.data.MAX_FEED_ROWS
import app.farma.android.data.MAX_LIVESTOCK_ROWS

/**
 * Small "Edit list" sheet: add/remove species and feed rows with contract rules applied —
 * trimmed names, 1–40 chars for species, 1–50 for feeds, no case-insensitive duplicates,
 * at most 50 rows, and at least one row of each kind.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditListSheet(store: FarmaStore, state: AppState, onDismiss: () -> Unit) {
    val report = state.report ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var speciesInput by rememberSaveable { mutableStateOf("") }
    var feedInput by rememberSaveable { mutableStateOf("") }
    var speciesError by remember { mutableStateOf<String?>(null) }
    var feedError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = FarmaColors.Page,
        dragHandle = { BottomSheetDefaults.DragHandle(color = FarmaColors.Line) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Edit list",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = FarmaColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = FarmaColors.Quiet)
                }
            }
            Text(
                text = "Add or remove species and feed rows. Rows you keep keep their counts, balances and usage.",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = FarmaColors.Quiet,
            )
            Spacer(Modifier.height(16.dp))

            // ---- LIVESTOCK COUNT ------------------------------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("LIVESTOCK COUNT", modifier = Modifier.weight(1f))
                Text(
                    text = "${report.livestock.size} of $MAX_LIVESTOCK_ROWS",
                    fontSize = 11.sp,
                    color = FarmaColors.Faint,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(FarmaColors.Surface)
                    .border(1.dp, FarmaColors.Line, RoundedCornerShape(18.dp))
            ) {
                report.livestock.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(color = FarmaColors.Line)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.species,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = FarmaColors.Ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 10.dp, horizontal = 0.dp),
                        )
                        IconButton(
                            onClick = { speciesError = store.removeSpecies(index) },
                            enabled = report.livestock.size > 1,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove ${row.species}",
                                tint = if (report.livestock.size > 1) FarmaColors.Red else FarmaColors.Faint,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }
            }
            if (report.livestock.size <= 1) {
                Spacer(Modifier.height(4.dp))
                Text("Keep at least one species on the list.", fontSize = 11.5.sp, color = FarmaColors.Quiet)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = speciesInput,
                    onValueChange = {
                        speciesInput = it.take(80)
                        speciesError = null
                    },
                    placeholder = { Text("Add a species") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    isError = speciesError != null,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val err = store.addSpecies(speciesInput)
                        if (err == null) {
                            speciesInput = ""
                            speciesError = null
                        } else {
                            speciesError = err
                        }
                    },
                    enabled = speciesInput.isNotBlank(),
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FarmaColors.Green,
                        contentColor = Color.White,
                        disabledContainerColor = FarmaColors.Card,
                        disabledContentColor = FarmaColors.Faint,
                    ),
                ) {
                    Text("Add", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            speciesError?.let { message ->
                Spacer(Modifier.height(4.dp))
                Text(message, fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Red)
            }

            Spacer(Modifier.height(18.dp))

            // ---- FEED -----------------------------------------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("FEED", modifier = Modifier.weight(1f))
                Text(
                    text = "${report.feeds.size} of $MAX_FEED_ROWS",
                    fontSize = 11.sp,
                    color = FarmaColors.Faint,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(FarmaColors.Surface)
                    .border(1.dp, FarmaColors.Line, RoundedCornerShape(18.dp))
            ) {
                report.feeds.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(color = FarmaColors.Line)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.name,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = FarmaColors.Ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 10.dp),
                        )
                        IconButton(
                            onClick = { feedError = store.removeFeed(index) },
                            enabled = report.feeds.size > 1,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove ${row.name}",
                                tint = if (report.feeds.size > 1) FarmaColors.Red else FarmaColors.Faint,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }
            }
            if (report.feeds.size <= 1) {
                Spacer(Modifier.height(4.dp))
                Text("Keep at least one feed on the list.", fontSize = 11.5.sp, color = FarmaColors.Quiet)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = feedInput,
                    onValueChange = {
                        feedInput = it.take(80)
                        feedError = null
                    },
                    placeholder = { Text("Add a feed (bags)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = farmFieldColors(),
                    isError = feedError != null,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val err = store.addFeed(feedInput)
                        if (err == null) {
                            feedInput = ""
                            feedError = null
                        } else {
                            feedError = err
                        }
                    },
                    enabled = feedInput.isNotBlank(),
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FarmaColors.Green,
                        contentColor = Color.White,
                        disabledContainerColor = FarmaColors.Card,
                        disabledContentColor = FarmaColors.Faint,
                    ),
                ) {
                    Text("Add", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            feedError?.let { message ->
                Spacer(Modifier.height(4.dp))
                Text(message, fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Red)
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FarmaColors.Green, contentColor = Color.White),
            ) {
                Text("Done", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
