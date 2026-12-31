package app.farma.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.AppState
import app.farma.android.domain.SyncPillKind
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- small shared helpers -------------------------------------------------------------

fun pillPalette(kind: SyncPillKind): Pair<Color, Color> = when (kind) {
    SyncPillKind.SYNCED -> FarmaColors.GreenMist to FarmaColors.GreenDark
    SyncPillKind.SYNCING, SyncPillKind.PENDING -> FarmaColors.BlueSoft to FarmaColors.Blue
    SyncPillKind.OFFLINE -> FarmaColors.AmberSoft to FarmaColors.Amber
    SyncPillKind.ERROR, SyncPillKind.INVALID -> FarmaColors.RedSoft to FarmaColors.Red
}

fun formatLastSync(ms: Long?): String {
    if (ms == null || ms <= 0L) return "Never"
    return try {
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    } catch (_: Exception) {
        "Never"
    }
}

fun serverHost(url: String): String =
    url.removePrefix("https://").removePrefix("http://").trimEnd('/')

@Composable
fun farmFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = FarmaColors.Green,
    unfocusedBorderColor = FarmaColors.Line,
    disabledBorderColor = FarmaColors.Line,
    errorBorderColor = FarmaColors.Red,
    focusedLabelColor = FarmaColors.GreenDark,
    unfocusedLabelColor = FarmaColors.Quiet,
    disabledLabelColor = FarmaColors.Faint,
    focusedTextColor = FarmaColors.Ink,
    unfocusedTextColor = FarmaColors.Ink,
    disabledTextColor = FarmaColors.Quiet,
    cursorColor = FarmaColors.Green,
    focusedContainerColor = FarmaColors.Surface,
    unfocusedContainerColor = FarmaColors.Surface,
    disabledContainerColor = FarmaColors.Surface,
    errorContainerColor = FarmaColors.Surface,
)

// ---- building blocks ------------------------------------------------------------------

@Composable
fun Wordmark(fontSize: Int = 28) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size((fontSize * 0.32f).dp)
                .clip(CircleShape)
                .background(FarmaColors.Green)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Farma",
            fontSize = fontSize.sp,
            fontWeight = FontWeight.Bold,
            color = FarmaColors.Ink,
            letterSpacing = (-0.6).sp,
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.0.sp,
        color = FarmaColors.GreenDark,
        modifier = modifier.padding(bottom = 6.dp),
    )
}

@Composable
fun PillTag(text: String, bg: Color = FarmaColors.GreenMist, fg: Color = FarmaColors.GreenDark) {
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** White rounded section used for LIVESTOCK COUNT, TODAY'S CHANGES and FEED. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(FarmaColors.Surface)
            .border(1.dp, FarmaColors.Line, RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.0.sp,
                color = FarmaColors.GreenDark,
                modifier = Modifier.weight(1f),
            )
            if (caption != null) {
                Text(text = caption, fontSize = 11.sp, color = FarmaColors.Quiet, maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

/** Big round-ish −/+ button (48dp touch target) for the steppers. */
@Composable
fun StepButton(
    symbol: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    val background = if (enabled) FarmaColors.GreenMist else FarmaColors.Card
    val foreground = if (enabled) FarmaColors.GreenDark else FarmaColors.Faint
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(15.dp))
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            fontSize = 25.sp,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = 2.dp),
        )
    }
}

/**
 * `[−] value [+]` where tapping the value opens the type-a-number dialog.
 * Disabled buttons keep the layout stable; the big value stays easy to tap.
 */
@Composable
fun Stepper(
    value: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    onTapValue: () -> Unit,
    decrementDescription: String,
    incrementDescription: String,
    valueDescription: String,
    modifier: Modifier = Modifier,
    decrementEnabled: Boolean = true,
    incrementEnabled: Boolean = true,
    valueFontSize: Int = 21,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        StepButton(
            symbol = "−",
            contentDescription = decrementDescription,
            enabled = decrementEnabled,
            onClick = onDecrement,
        )
        Text(
            text = value,
            fontSize = valueFontSize.sp,
            fontWeight = FontWeight.Bold,
            color = FarmaColors.Ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .widthIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = "Type a value", onClick = onTapValue)
                .semantics { contentDescription = valueDescription }
                .padding(horizontal = 6.dp, vertical = 10.dp),
        )
        StepButton(
            symbol = "+",
            contentDescription = incrementDescription,
            enabled = incrementEnabled,
            onClick = onIncrement,
        )
    }
}

@Composable
fun SyncPill(state: AppState, onClick: () -> Unit) {
    val kind = state.pillKind()
    val (background, foreground) = pillPalette(kind)
    val icon: ImageVector? = when (kind) {
        SyncPillKind.SYNCED -> Icons.Rounded.CloudDone
        SyncPillKind.SYNCING, SyncPillKind.PENDING -> Icons.Rounded.Sync
        SyncPillKind.OFFLINE -> Icons.Rounded.CloudOff
        SyncPillKind.ERROR, SyncPillKind.INVALID -> Icons.Rounded.ErrorOutline
    }
    // Tap retries a failed/offline sync or refreshes a synced farm; nothing to tap while
    // syncing or while the report itself needs fixing.
    val clickable = kind != SyncPillKind.SYNCING && kind != SyncPillKind.INVALID
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .then(
                if (clickable) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (kind == SyncPillKind.SYNCING) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                color = foreground,
                strokeWidth = 2.dp,
            )
            Spacer(Modifier.width(5.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = state.pillLabel(),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

enum class BannerTone { INFO, SUCCESS, WARN, ERROR }

@Composable
fun InfoBanner(
    text: String,
    tone: BannerTone = BannerTone.INFO,
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val background = when (tone) {
        BannerTone.INFO -> FarmaColors.BlueSoft
        BannerTone.SUCCESS -> FarmaColors.GreenMist
        BannerTone.WARN -> FarmaColors.AmberSoft
        BannerTone.ERROR -> FarmaColors.RedSoft
    }
    val foreground = when (tone) {
        BannerTone.INFO -> FarmaColors.Blue
        BannerTone.SUCCESS -> FarmaColors.GreenDark
        BannerTone.WARN -> FarmaColors.Amber
        BannerTone.ERROR -> FarmaColors.Red
    }
    val icon: ImageVector = when (tone) {
        BannerTone.INFO -> Icons.Rounded.Info
        BannerTone.SUCCESS -> Icons.Rounded.CheckCircle
        BannerTone.WARN -> Icons.Rounded.WarningAmber
        BannerTone.ERROR -> Icons.Rounded.ErrorOutline
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            if (title != null) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = foreground)
                Spacer(Modifier.height(2.dp))
            }
            Text(text, fontSize = 12.5.sp, lineHeight = 18.sp, color = foreground)
        }
        if (action != null) {
            Spacer(Modifier.width(6.dp))
            action()
        }
    }
}

/** Banner listing validation/sync errors with path-prefixed messages. */
@Composable
fun ErrorListBanner(title: String, errors: List<String>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FarmaColors.RedSoft)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = FarmaColors.Red, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Red)
            errors.forEach { message ->
                Spacer(Modifier.height(2.dp))
                Text("• $message", fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Red)
            }
        }
    }
}

/**
 * Small modal for "tap the number to type it": validates inline (including feed balance
 * errors returned by the store) and keeps the dialog open when the value is not accepted.
 */
@Composable
fun EditNumberDialog(
    title: String,
    initial: String,
    allowDecimal: Boolean,
    onDismiss: () -> Unit,
    onCommit: (String) -> String?,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length))) }
    var error: String? by remember { mutableStateOf(null) }
    val focusRequester = remember { FocusRequester() }
    val commit: () -> Unit = {
        val problem = onCommit(value.text)
        if (problem == null) onDismiss() else error = problem
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FarmaColors.Page,
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink)
        },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        error = null
                    },
                    singleLine = true,
                    enabled = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (allowDecimal) KeyboardType.Decimal else KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { commit() }),
                    colors = farmFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                Spacer(Modifier.height(8.dp))
                val problem = error
                if (problem != null) {
                    Text(problem, fontSize = 12.5.sp, lineHeight = 17.sp, color = FarmaColors.Red)
                } else {
                    Text(
                        text = if (allowDecimal) "Bags, up to 2 decimal places." else "Whole numbers only, 0 to 1,000,000.",
                        fontSize = 11.5.sp,
                        color = FarmaColors.Faint,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { commit() }) {
                Text("Save", color = FarmaColors.GreenDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FarmaColors.Quiet)
            }
        },
    )

    LaunchedEffect(Unit) {
        delay(180)
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {
            // Keyboard focus is best-effort; tapping the field still works.
        }
    }
}

/** A two-option segmented switch used on the first-run screen. */
@Composable
fun ModeTab(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) FarmaColors.Green else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) Color.White else FarmaColors.Quiet,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/** Small helper for rows like "Label ............ value" used in Settings. */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color = FarmaColors.Ink) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 12.5.sp, color = FarmaColors.Quiet)
        Spacer(Modifier.width(12.dp))
        Text(value, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = valueColor, textAlign = TextAlign.End)
    }
}
