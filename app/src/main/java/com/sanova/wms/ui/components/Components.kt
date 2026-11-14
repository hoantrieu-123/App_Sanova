@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sanova.wms.R
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.TransportState
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// ---------------------------------------------------------------- định dạng

object Fmt {
    private val date = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val dayMonth = DateTimeFormatter.ofPattern("dd/MM")
    fun date(d: LocalDate?): String = d?.format(date) ?: "—"
    fun date(iso: String?): String = iso?.let { runCatching { LocalDate.parse(it).format(date) }.getOrNull() } ?: "—"
    fun dateTime(epoch: Long?, zone: String? = null): String = epoch?.let {
        val z = Instant.ofEpochMilli(it).atZone(zone?.let(ZoneId::of) ?: ZoneId.systemDefault())
        "${z.format(time)} · ${z.format(date)}"
    } ?: "—"
    fun shortDateTime(epoch: Long?): String = epoch?.let {
        val z = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
        "${z.format(dayMonth)} · ${z.format(time)}"
    } ?: "—"
    fun time(epoch: Long?): String = epoch?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(time) } ?: "—"
}

@Composable fun pcsText(n: Int): String = stringResource(R.string.unit_pcs, n)
@Composable fun boxText(n: Int): String = pluralStringResource(R.plurals.unit_boxes, n, n)

// ---------------------------------------------------------------- khung màn hình

@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState? = null,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        bottomBar = bottomBar,
        content = content,
    )
}

/** Vùng hành động cố định dưới: tối đa một nút nhấn mạnh; tránh bị bàn phím/thanh hệ thống che. */
@Composable
fun BottomActions(
    primaryText: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
    loading: Boolean = false,
    hint: String? = null,
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Spacing.lg)) {
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(Spacing.sm))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (secondaryText != null && onSecondary != null) {
                    OutlinedButton(onClick = onSecondary, modifier = Modifier.weight(1f).heightIn(min = 56.dp), enabled = !loading) {
                        Text(secondaryText, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                }
                Button(onClick = onPrimary, enabled = primaryEnabled && !loading, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Text(primaryText, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                }
            }
        }
    }
}

@Composable
fun SanovaCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, selected: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, border = border, colors = colors) {
            Column(Modifier.padding(Spacing.md), content = content)
        }
    } else {
        Card(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, border = border, colors = colors) {
            Column(Modifier.padding(Spacing.md), content = content)
        }
    }
}

@Composable
fun KeyValue(label: String, value: String, emphasis: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(0.45f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.55f), style = if (emphasis) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            fontWeight = if (emphasis) FontWeight.SemiBold else FontWeight.Medium)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.md, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

// ---------------------------------------------------------------- trạng thái: luôn có chữ + icon, không chỉ màu

data class StatusVisual(val label: String, val icon: ImageVector, val container: Color, val content: Color)

@Composable
fun statusVisual(status: String, transport: String? = null): StatusVisual {
    if (status == BusinessStatus.PENDING_SYNC.name) when (transport) {
        TransportState.UNKNOWN_RESULT.name -> return StatusVisual(stringResource(R.string.status_unknown), Icons.Filled.SyncProblem, SanovaColors.WarningContainer, SanovaColors.WarningContent)
        TransportState.SENDING.name -> return StatusVisual(stringResource(R.string.status_sending), Icons.Filled.Sync, SanovaColors.SecondaryContainer, SanovaColors.OnSecondaryContainer)
        TransportState.BLOCKED.name -> return StatusVisual(stringResource(R.string.status_blocked), Icons.Filled.WarningAmber, SanovaColors.WarningContainer, SanovaColors.WarningContent)
        TransportState.RETRY_WAIT.name -> return StatusVisual(stringResource(R.string.status_waiting), Icons.Filled.HourglassTop, SanovaColors.WarningContainer, SanovaColors.WarningContent)
    }
    return when (status) {
        BusinessStatus.DRAFT.name -> StatusVisual(stringResource(R.string.status_draft), Icons.Filled.Edit, SanovaColors.SecondaryContainer, SanovaColors.OnSecondaryContainer)
        BusinessStatus.PENDING_SYNC.name -> StatusVisual(stringResource(R.string.status_pending), Icons.Filled.HourglassTop, SanovaColors.WarningContainer, SanovaColors.WarningContent)
        BusinessStatus.SYNCED.name -> StatusVisual(stringResource(R.string.status_synced), Icons.Filled.CheckCircle, SanovaColors.SuccessContainer, SanovaColors.SuccessContent)
        else -> StatusVisual(stringResource(R.string.status_needs_action), Icons.Filled.ErrorOutline, SanovaColors.ErrorContainer, SanovaColors.Error)
    }
}

@Composable
fun StatusBadge(status: String, transport: String? = null) {
    val v = statusVisual(status, transport)
    Row(
        Modifier.background(v.container, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(v.icon, contentDescription = null, tint = v.content, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(v.label, style = MaterialTheme.typography.labelMedium, color = v.content)
    }
}

enum class BannerKind { INFO, OFFLINE, WARNING, ERROR, SUCCESS }

/** Một banner trung tính cho một tình trạng: đã xảy ra gì → ảnh hưởng → làm gì tiếp. */
@Composable
fun Banner(kind: BannerKind, title: String, message: String? = null, modifier: Modifier = Modifier, actionText: String? = null, onAction: (() -> Unit)? = null) {
    val (bg, fg, icon) = when (kind) {
        BannerKind.INFO -> Triple(SanovaColors.SecondaryContainer, SanovaColors.OnSecondaryContainer, Icons.Filled.Info)
        BannerKind.OFFLINE -> Triple(SanovaColors.SecondaryContainer, SanovaColors.OnSecondaryContainer, Icons.Filled.CloudOff)
        BannerKind.WARNING -> Triple(SanovaColors.WarningContainer, SanovaColors.WarningContent, Icons.Filled.WarningAmber)
        BannerKind.ERROR -> Triple(SanovaColors.ErrorContainer, SanovaColors.Error, Icons.Filled.ErrorOutline)
        BannerKind.SUCCESS -> Triple(SanovaColors.SuccessContainer, SanovaColors.SuccessContent, Icons.Filled.CheckCircle)
    }
    Surface(color = bg, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(Spacing.md), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.sm))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg)
                if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurface)
                if (actionText != null && onAction != null) {
                    TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(actionText) }
                }
            }
        }
    }
}

@Composable
fun OfflineBanner(modifier: Modifier = Modifier, savedAt: Long? = null) {
    Banner(BannerKind.OFFLINE, stringResource(R.string.offline_title),
        if (savedAt != null) stringResource(R.string.offline_message_at, Fmt.dateTime(savedAt)) else stringResource(R.string.offline_message), modifier)
}

@Composable
fun DataStamp(savedAt: Long?, modifier: Modifier = Modifier) {
    Text(
        if (savedAt != null) stringResource(R.string.data_loaded_at, Fmt.dateTime(savedAt)) else stringResource(R.string.data_none),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier,
    )
}

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String?, modifier: Modifier = Modifier, actionText: String? = null, onAction: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
        Spacer(Modifier.size(Spacing.md))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionText != null && onAction != null) {
            Spacer(Modifier.size(Spacing.md))
            OutlinedButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(actionText) }
        }
    }
}

@Composable
fun LoadingBlock(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(Spacing.md))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun NavRow(title: String, subtitle: String?, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SanovaCard(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(Spacing.md))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------- trường nhập

@Composable
fun TextInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    supporting: String? = null,
    required: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    readOnly: Boolean = false,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailing: @Composable (() -> Unit)? = null,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(if (required) "$label *" else label) },
        isError = error != null,
        supportingText = (error ?: supporting)?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = minLines,
        readOnly = readOnly,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        trailingIcon = trailing,
        placeholder = placeholder?.let { { Text(it) } },
        shape = MaterialTheme.shapes.small,
    )
}

/** Ô số nguyên: chỉ nhận chữ số; kiểm tra phạm vi ở ViewModel (dán dữ liệu cũng được lọc). */
@Composable
fun NumberInput(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null,
    supporting: String? = null, required: Boolean = false, enabled: Boolean = true) {
    TextInput(label, value, { v -> onValueChange(v.filter { it.isDigit() }.take(6)) }, modifier, error, supporting, required,
        keyboardType = KeyboardType.Number, enabled = enabled)
}

/** Ô chọn từ danh mục (không cho gõ tự do). */
@Composable
fun SelectorField(label: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier, error: String? = null,
    supporting: String? = null, required: Boolean = false, enabled: Boolean = true, placeholder: String? = null) {
    val desc = stringResource(R.string.common_select_label, label)
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (required) "$label *" else label) },
            placeholder = placeholder?.let { { Text(it) } },
            isError = error != null,
            supportingText = (error ?: supporting)?.let { { Text(it) } },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
            shape = MaterialTheme.shapes.small,
        )
        Box(Modifier.matchParentSize().padding(bottom = if (error != null || supporting != null) 20.dp else 0.dp)
            .clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = desc })
    }
}

@Composable
fun DateInput(label: String, date: LocalDate?, onChange: (LocalDate) -> Unit, modifier: Modifier = Modifier, error: String? = null,
    required: Boolean = false, maxDate: LocalDate? = null, minDate: LocalDate? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    SelectorField(label, date?.let { Fmt.date(it) }, onClick = { open = true }, modifier = modifier, error = error, required = required)
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (date ?: maxDate ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val d = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                    return (maxDate == null || !d.isAfter(maxDate)) && (minDate == null || !d.isBefore(minDate))
                }
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text(stringResource(R.string.common_select)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.common_cancel)) } },
        ) { DatePicker(state = state) }
    }
}

data class SelectorOption(val id: String, val title: String, val subtitle: String? = null, val enabled: Boolean = true, val reason: String? = null,
    val search: String = title)

/** Danh mục dài có tìm kiếm; mỗi lần chỉ mở một selector. */
@Composable
fun SelectorSheet(title: String, options: List<SelectorOption>, selectedId: String?, onSelect: (SelectorOption) -> Unit, onDismiss: () -> Unit,
    searchable: Boolean = options.size > 8) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (searchable) {
                Spacer(Modifier.size(Spacing.sm))
                TextInput(stringResource(R.string.common_search), query, { query = it }, trailing = { Icon(Icons.Filled.Search, null) })
            }
            val q = query.trim().lowercase()
            LazyColumn(Modifier.padding(vertical = Spacing.sm)) {
                items(options.filter { q.isEmpty() || it.search.lowercase().contains(q) || it.title.lowercase().contains(q) }, key = { it.id }) { o ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = o.enabled) { onSelect(o) }.padding(vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(o.title, style = MaterialTheme.typography.bodyLarge,
                                color = if (o.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                            val sub = listOfNotNull(o.subtitle, o.reason).joinToString(" · ")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (o.id == selectedId) Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.common_selected), tint = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            Spacer(Modifier.size(Spacing.xl))
        }
    }
}

// ---------------------------------------------------------------- hộp thoại

@Composable
fun ConfirmDialog(title: String, message: String, confirmText: String, onConfirm: () -> Unit, onDismiss: () -> Unit, dismissText: String? = null,
    destructive: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissText ?: stringResource(R.string.common_cancel)) } },
    )
}

/** D02: rời trang khi còn thay đổi: Tiếp tục sửa / Lưu nháp / Bỏ thay đổi. */
@Composable
fun UnsavedChangesDialog(onKeepEditing: () -> Unit, onSaveDraft: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.unsaved_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(R.string.unsaved_message))
                OutlinedButton(onClick = onKeepEditing, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.unsaved_keep)) }
                Button(onClick = onSaveDraft, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.unsaved_save_draft)) }
                TextButton(onClick = onDiscard, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.unsaved_discard), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {},
    )
}

// ---------------------------------------------------------------- bước

@Composable
fun StepIndicator(steps: List<String>, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, label ->
            val active = i <= current
            Box(
                Modifier.size(24.dp).background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = if (active) Color.White else SanovaColors.OnSurfaceVariant) }
            Spacer(Modifier.width(Spacing.xs))
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (i == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            if (i < steps.lastIndex) Spacer(Modifier.width(Spacing.md))
        }
    }
}

// ---------------------------------------------------------------- icon box theo mùi (hình thùng + dấu nhận diện mặt trước)

private val scentAccent = mapOf(
    "LEMONGRASS" to Color(0xFF5E8C31), "PEACH" to Color(0xFFD9774B), "OCEAN" to Color(0xFF2F78A8), "LAVENDER" to Color(0xFF7A5BA6),
    "VANI" to Color(0xFFB08A3E), "MELON" to Color(0xFF4F9A6E), "GENTLEMAN" to Color(0xFF3B4C63), "MOTION" to Color(0xFFB2463F),
)

@Composable
fun ScentBoxIcon(productCode: String?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val stroke = SanovaColors.OnSurface
    val accent = scentAccent[productCode] ?: SanovaColors.Outline
    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        val w = this.size.width
        val h = this.size.height
        val s = Stroke(width = w * 0.05f)
        // Thùng: mặt trước + nắp
        val front = Path().apply {
            moveTo(w * 0.12f, h * 0.32f); lineTo(w * 0.70f, h * 0.32f); lineTo(w * 0.70f, h * 0.90f); lineTo(w * 0.12f, h * 0.90f); close()
        }
        val top = Path().apply {
            moveTo(w * 0.12f, h * 0.32f); lineTo(w * 0.30f, h * 0.12f); lineTo(w * 0.88f, h * 0.12f); lineTo(w * 0.70f, h * 0.32f)
        }
        val side = Path().apply { moveTo(w * 0.70f, h * 0.90f); lineTo(w * 0.88f, h * 0.70f); lineTo(w * 0.88f, h * 0.12f) }
        drawPath(front, Color.White)
        drawPath(front, stroke, style = s)
        drawPath(top, stroke, style = s)
        drawPath(side, stroke, style = s)
        val cx = w * 0.41f
        val cy = h * 0.61f
        val r = w * 0.16f
        val e = Stroke(width = w * 0.055f)
        when (productCode) {
            "LEMONGRASS" -> { drawLine(accent, Offset(cx - r, cy + r), Offset(cx + r * 0.6f, cy - r), w * 0.06f); drawLine(accent, Offset(cx - r * 0.4f, cy + r), Offset(cx + r, cy - r * 0.6f), w * 0.06f) }
            "PEACH" -> { drawCircle(accent, r * 0.85f, Offset(cx, cy + r * 0.1f)); drawLine(stroke, Offset(cx, cy - r * 0.75f), Offset(cx + r * 0.4f, cy - r * 1.1f), w * 0.04f) }
            "OCEAN" -> for (k in 0..1) {
                val y = cy - r * 0.4f + k * r * 0.8f
                val p = Path().apply { moveTo(cx - r, y); quadraticTo(cx - r * 0.5f, y - r * 0.5f, cx, y); quadraticTo(cx + r * 0.5f, y + r * 0.5f, cx + r, y) }
                drawPath(p, accent, style = e)
            }
            "LAVENDER" -> { drawLine(accent, Offset(cx, cy + r), Offset(cx, cy - r), w * 0.04f); for (k in 0..2) drawCircle(accent, r * 0.22f, Offset(cx + (if (k % 2 == 0) -1 else 1) * r * 0.3f, cy - r * 0.6f + k * r * 0.5f)) }
            "VANI" -> { for (k in 0..4) { val a = Math.toRadians(k * 72.0); drawCircle(accent, r * 0.32f, Offset(cx + (r * 0.55f * Math.cos(a)).toFloat(), cy + (r * 0.55f * Math.sin(a)).toFloat())) }; drawCircle(Color.White, r * 0.22f, Offset(cx, cy)) }
            "MELON" -> { drawCircle(accent, r, Offset(cx, cy), style = e); drawLine(accent, Offset(cx, cy - r), Offset(cx, cy + r), w * 0.035f); drawLine(accent, Offset(cx - r * 0.6f, cy - r * 0.7f), Offset(cx - r * 0.6f, cy + r * 0.7f), w * 0.03f); drawLine(accent, Offset(cx + r * 0.6f, cy - r * 0.7f), Offset(cx + r * 0.6f, cy + r * 0.7f), w * 0.03f) }
            "GENTLEMAN" -> { val p = Path().apply { moveTo(cx, cy); lineTo(cx - r, cy - r * 0.6f); lineTo(cx - r, cy + r * 0.6f); close(); moveTo(cx, cy); lineTo(cx + r, cy - r * 0.6f); lineTo(cx + r, cy + r * 0.6f); close() }; drawPath(p, accent) }
            "MOTION" -> for (k in 0..2) drawLine(accent, Offset(cx - r + k * r * 0.3f, cy - r * 0.6f + k * r * 0.6f), Offset(cx + r, cy - r * 0.6f + k * r * 0.6f), w * 0.045f)
            else -> drawRect(accent, Offset(cx - r * 0.5f, cy - r * 0.5f), Size(r, r))
        }
    }
}

/** Dòng box: icon → mã + mùi → vị trí/ngày → PCS. Checkbox chọn tách biệt với trạng thái đồng bộ. */
@Composable
fun BoxRow(
    code: String,
    productCode: String,
    pcs: Int,
    location: String?,
    modifier: Modifier = Modifier,
    receivedDate: String? = null,
    shelvedDate: String? = null,
    note: String? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    onToggle: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val click = onToggle ?: onClick
    SanovaCard(modifier, onClick = if (enabled) click else null, selected = selected == true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) {
                val onChecked: ((Boolean) -> Unit)? = if (enabled && onToggle != null) { { _ -> onToggle() } } else null
                androidx.compose.material3.Checkbox(checked = selected, onCheckedChange = onChecked, enabled = enabled)
            }
            ScentBoxIcon(productCode)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(code, style = MaterialTheme.typography.titleMedium)
                Text(productCode, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (location != null) Text(location, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = SanovaColors.WarningContent)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(pcsText(pcs), style = MaterialTheme.typography.titleSmall)
                if (receivedDate != null) Text(stringResource(R.string.box_received_on, Fmt.date(receivedDate)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (shelvedDate != null) Text(stringResource(R.string.box_shelved_on, Fmt.date(shelvedDate)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                trailing?.invoke()
            }
        }
    }
}

@Composable
fun PageColumn(padding: PaddingValues, content: LazyListContent) {
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.md, bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        content = content,
    )
}

typealias LazyListContent = androidx.compose.foundation.lazy.LazyListScope.() -> Unit

@Composable
fun TileButton(title: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, badge: String? = null) {
    SanovaCard(modifier.heightIn(min = 96.dp), onClick = onClick) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Spacer(Modifier.size(Spacing.sm))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (badge != null) Text(badge, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun BoxIconPlaceholder() = Icon(Icons.Outlined.Inventory2, contentDescription = null)
