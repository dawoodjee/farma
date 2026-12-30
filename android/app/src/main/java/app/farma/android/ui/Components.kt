@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package app.farma.android.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// ---------------------------------------------------------------------------------------------
// Brand, cards, buttons
// ---------------------------------------------------------------------------------------------

@Composable
fun FarmaWordmark(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(FarmaColors.Green)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            "Farma", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp,
            letterSpacing = (-0.4).sp
        )
    }
}

@Composable
fun FarmaCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = FarmaColors.Surface,
    border: Color? = FarmaColors.Line,
    padding: Dp = 16.dp,
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.then(if (onClick != null) Modifier.clip(shape).clickable { onClick() } else Modifier),
        shape = shape, color = containerColor,
        border = border?.let { BorderStroke(1.dp, it) }
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun PrimaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: ImageVector? = null, container: Color = FarmaColors.Green
) {
    Surface(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = if (enabled) container else Color(0xFFB9C9BC),
        contentColor = Color.White,
        modifier = modifier.heightIn(min = 54.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (enabled) Color.White else Color.White.copy(alpha = 0.85f))
        }
    }
}

@Composable
fun SoftButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: ImageVector? = null, container: Color = FarmaColors.Side, contentColor: Color = FarmaColors.Ink
) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(18.dp),
        color = if (enabled) container else FarmaColors.Page,
        contentColor = if (enabled) contentColor else FarmaColors.Faint,
        border = BorderStroke(1.dp, FarmaColors.Line),
        modifier = modifier.heightIn(min = 52.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(7.dp))
            }
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun CircleStepButton(
    icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true, contentDescription: String,
    modifier: Modifier = Modifier, size: Dp = 56.dp, container: Color = FarmaColors.Surface
) {
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape,
        color = if (enabled) container else FarmaColors.Page,
        contentColor = if (enabled) FarmaColors.Ink else FarmaColors.Faint,
        border = BorderStroke(1.dp, FarmaColors.Line),
        modifier = modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(size * 0.42f))
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (actionLabel != null && onAction != null) {
            Surface(onClick = onAction, shape = RoundedCornerShape(12.dp), color = Color.Transparent) {
                Text(
                    actionLabel, color = FarmaColors.GreenDark, fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
        }
        trailing()
    }
}

@Composable
fun BackTitle(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircleStepButton(Icons.Rounded.ArrowBack, onBack, contentDescription = "Back", size = 46.dp, container = FarmaColors.Side)
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun EmojiBadge(emoji: String, modifier: Modifier = Modifier, size: Dp = 46.dp, background: Color = FarmaColors.GreenMist) {
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(background),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = (size.value * 0.48f).sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun StatusBadge(text: String, background: Color, foreground: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(background).padding(horizontal = 9.dp, vertical = 4.dp)) {
        Text(text, color = foreground, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
    }
}

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier, tone: BannerTone = BannerTone.INFO) {
    val bg = when (tone) {
        BannerTone.INFO -> FarmaColors.BlueSoft
        BannerTone.WARN -> FarmaColors.AmberSoft
        BannerTone.ERROR -> FarmaColors.RedSoft
        BannerTone.GOOD -> FarmaColors.GreenMist
    }
    val fg = when (tone) {
        BannerTone.INFO -> FarmaColors.Blue
        BannerTone.WARN -> FarmaColors.Amber
        BannerTone.ERROR -> FarmaColors.Red
        BannerTone.GOOD -> FarmaColors.GreenDeep
    }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).padding(horizontal = 14.dp, vertical = 11.dp)) {
        Text(text, color = fg, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    }
}

enum class BannerTone { INFO, WARN, ERROR, GOOD }

@Composable
fun EmptyState(
    emoji: String, title: String, body: String, modifier: Modifier = Modifier,
    actionText: String? = null, onAction: (() -> Unit)? = null
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EmojiBadge(emoji, size = 64.dp)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            PrimaryButton(actionText, onAction, modifier = Modifier.widthIn(min = 190.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Steppers and inputs
// ---------------------------------------------------------------------------------------------

@Composable
fun PresetChip(
    label: String, selected: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, leading: String? = null
) {
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(13.dp),
        color = if (selected) FarmaColors.GreenSoft else FarmaColors.Surface,
        contentColor = if (selected) FarmaColors.GreenDeep else FarmaColors.Ink,
        border = BorderStroke(1.dp, if (selected) FarmaColors.Green.copy(alpha = 0.45f) else FarmaColors.Line),
        modifier = modifier.heightIn(min = 42.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                Text(leading, fontSize = 15.sp)
                Spacer(Modifier.width(6.dp))
            }
            Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceChips(
    options: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier,
    leadingEmoji: ((String) -> String)? = null
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            PresetChip(option, selected = option == selected, onClick = { onSelect(option) }, leading = leadingEmoji?.invoke(option))
        }
    }
}

/**
 * Large +/- quantity control with an optional typed field and common presets. Typing is
 * helpful for stock takes and weigh-ins; the steppers are the primary low-literacy path.
 */
@Composable
fun QtyInput(
    value: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier,
    step: Double = 1.0, min: Double = 0.0, max: Double? = null, unit: String = "",
    presets: List<Double> = emptyList(), integer: Boolean = false, suffixAtEnd: Boolean = true
) {
    fun format(v: Double): String = if (integer) v.toInt().toString() else Numbers.qty(v)
    fun clamp(v: Double): Double {
        val lower = v.coerceAtLeast(min)
        val capped = if (max != null) lower.coerceAtMost(max) else lower
        return Numbers.round2(capped)
    }
    var text by remember { mutableStateOf(format(value)) }
    LaunchedEffect(value) {
        val parsed = Numbers.parse(text)
        if (parsed == null || kotlin.math.abs(parsed - value) > 0.0001) text = format(value)
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircleStepButton(
                Icons.Rounded.Remove, onClick = { onChange(clamp(value - step)) },
                enabled = value - step >= min - 0.0001, contentDescription = "Decrease"
            )
            Surface(
                shape = RoundedCornerShape(18.dp), color = FarmaColors.Card,
                border = BorderStroke(1.dp, FarmaColors.Line), modifier = Modifier.weight(1f).height(60.dp)
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }.take(8)
                            text = filtered
                            Numbers.parse(filtered)?.let { parsed ->
                                val bounded = clamp(parsed)
                                if (kotlin.math.abs(bounded - value) > 0.0001) onChange(bounded)
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal),
                        textStyle = TextStyle(
                            fontSize = 28.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink,
                            textAlign = TextAlign.Center
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(FarmaColors.Green),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                inner()
                            }
                        }
                    )
                    if (unit.isNotBlank()) {
                        Text(
                            unit, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FarmaColors.Quiet,
                            maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp, end = 1.dp)
                        )
                    }
                }
            }
            CircleStepButton(
                Icons.Rounded.Add, onClick = { onChange(clamp(value + step)) },
                enabled = max == null || value + step <= max + 0.0001, contentDescription = "Increase"
            )
        }
        if (presets.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { preset ->
                    PresetChip(
                        label = if (integer) preset.toInt().toString() else Numbers.qty(preset),
                        selected = kotlin.math.abs(value - preset) < 0.0001,
                        onClick = { onChange(clamp(preset)) }
                    )
                }
            }
        }
    }
}

@Composable
fun FarmaTextField(
    value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier,
    singleLine: Boolean = true, keyboardType: KeyboardType = KeyboardType.Text, minLines: Int = 1,
    enabled: Boolean = true, leading: String? = null, password: Boolean = false
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier.fillMaxWidth(),
        enabled = enabled, singleLine = singleLine, minLines = if (singleLine) 1 else minLines,
        placeholder = { Text(placeholder, color = FarmaColors.Faint, fontSize = 15.sp) },
        leadingIcon = if (leading != null) {
            { Text(leading, fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp)) }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(16.dp),
        textStyle = TextStyle(fontSize = 16.sp, color = FarmaColors.Ink, lineHeight = 22.sp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = FarmaColors.Green, unfocusedBorderColor = FarmaColors.Line,
            disabledBorderColor = FarmaColors.Line, focusedContainerColor = FarmaColors.Surface,
            unfocusedContainerColor = FarmaColors.Surface, disabledContainerColor = FarmaColors.Card,
            cursorColor = FarmaColors.Green, focusedTextColor = FarmaColors.Ink, unfocusedTextColor = FarmaColors.Ink
        )
    )
}

@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = FarmaColors.Quiet,
        modifier = modifier.padding(bottom = 6.dp)
    )
}

@Composable
fun FarmaSheet(
    title: String, onDismiss: () -> Unit, subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state, containerColor = FarmaColors.Page,
        dragHandle = { BottomSheetDefaults.DragHandle(color = FarmaColors.Line) }
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 20.dp).padding(bottom = 26.dp).navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium)
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                CircleStepButton(Icons.Rounded.Close, onDismiss, contentDescription = "Close", size = 42.dp, container = FarmaColors.Side)
            }
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
fun SheetActions(
    primaryText: String, onPrimary: () -> Unit, onCancel: (() -> Unit)? = null,
    enabled: Boolean = true, secondaryText: String = "Cancel"
) {
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onCancel != null) {
            SoftButton(secondaryText, onCancel, modifier = Modifier.weight(1f))
        }
        PrimaryButton(primaryText, onPrimary, enabled = enabled, modifier = Modifier.weight(if (onCancel != null) 1.35f else 1f))
    }
}

// ---------------------------------------------------------------------------------------------
// Date, photo
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    allowClear: Boolean = false, placeholder: String = "Choose a date"
) {
    var show by remember { mutableStateOf(false) }
    Column(modifier) {
        FieldLabel(label)
        Surface(
            onClick = { show = true }, shape = RoundedCornerShape(16.dp), color = FarmaColors.Surface,
            border = BorderStroke(1.dp, FarmaColors.Line), modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = FarmaColors.GreenDark, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (value.isBlank()) placeholder else Dates.display(value), fontSize = 15.sp, color = if (value.isBlank()) FarmaColors.Faint else FarmaColors.Ink, modifier = Modifier.weight(1f))
                if (allowClear && value.isNotBlank()) {
                    Surface(onClick = { onChange("") }, shape = CircleShape, color = FarmaColors.Side, modifier = Modifier.size(28.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear date", tint = FarmaColors.Quiet, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    }
    if (show) {
        val initial = Dates.parse(value)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        val d = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onChange(d.toString())
                    }
                    show = false
                }) { Text("Choose", color = FarmaColors.GreenDark, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Cancel", color = FarmaColors.Quiet) } }
        ) {
            DatePicker(state = pickerState, showModeToggle = false)
        }
    }
}

@Composable
fun PhotoThumb(path: String, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    var bitmap by remember(path) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(path) {
        bitmap = withContext(Dispatchers.IO) { Photos.load(path, 480) }
    }
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(14.dp)).background(FarmaColors.Card),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bitmap = bmp, contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text("📷", fontSize = (size.value * 0.3f).sp)
        }
    }
}

@Composable
fun PhotoField(photoPath: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String = "Photo (optional)") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) {
            scope.launch {
                val path = withContext(Dispatchers.IO) { Photos.save(context, bitmap) }
                if (path != null) {
                    error = ""
                    onChange(path)
                } else error = "Could not save that photo. Try again."
            }
        }
    }
    Column(modifier) {
        FieldLabel(label)
        if (photoPath.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PhotoThumb(photoPath, size = 88.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetChip("📷 Retake", onClick = {
                        try { launcher.launch(null) } catch (_: Exception) { error = "No camera app is available on this phone." }
                    })
                    PresetChip("Remove", onClick = { onChange("") })
                }
            }
        } else {
            Surface(
                onClick = {
                    try { launcher.launch(null) } catch (_: Exception) { error = "No camera app is available on this phone." }
                },
                shape = RoundedCornerShape(16.dp), color = FarmaColors.Card,
                border = BorderStroke(1.dp, FarmaColors.Line), modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = FarmaColors.GreenDark)
                    Spacer(Modifier.width(10.dp))
                    Text("Take a photo", color = FarmaColors.Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(error, color = FarmaColors.Red, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Navigation
// ---------------------------------------------------------------------------------------------

data class BottomTab(val key: String, val label: String, val icon: ImageVector)

val FarmaBottomTabs = listOf(
    BottomTab("home", "Home", Icons.Rounded.Home),
    BottomTab("herd", "Herd", Icons.Rounded.Pets),
    BottomTab("feed", "Feed", Icons.Rounded.Restaurant),
    BottomTab("stock", "Stock", Icons.Rounded.Inventory2),
    BottomTab("more", "More", Icons.Rounded.MoreHoriz)
)

@Composable
fun FarmaBottomBar(selected: String, onSelect: (String) -> Unit) {
    Surface(color = FarmaColors.Page) {
        Column {
            HorizontalDivider(color = FarmaColors.Line, thickness = 1.dp)
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                FarmaBottomTabs.forEach { tab ->
                    val active = tab.key == selected
                    Surface(
                        onClick = { onSelect(tab.key) }, shape = RoundedCornerShape(17.dp),
                        color = if (active) FarmaColors.GreenSoft else Color.Transparent,
                        contentColor = if (active) FarmaColors.GreenDeep else FarmaColors.Quiet,
                        modifier = Modifier.weight(1f).height(54.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(23.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(
                                tab.label, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Root shell for a main tab: page background + status bar padding. */
@Composable
fun TabPage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(FarmaColors.Page).statusBarsPadding()) { content() }
}
