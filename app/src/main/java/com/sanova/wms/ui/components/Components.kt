@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.annotation.DrawableRes
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sanova.wms.R
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.PackSizes
import com.sanova.wms.core.domain.TransportState
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

// Kích thước trong file này đo từ "Sanova Final MockUp.svg" (1 đơn vị SVG = 1 dp).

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

/**
 * Box tại một vị trí theo từng quy cách, mỗi số PCS/box một dòng, PCS tăng dần: "5 box × 48 PCS", dòng dưới "7 box × 50 PCS".
 * Các quy cách khác nhau không bị gộp thành một tổng. Vị trí trống: "0 box · 0 PCS".
 */
@Composable
fun boxSpecText(pcsPerBox: List<Int>): String {
    if (pcsPerBox.isEmpty()) return "${boxText(0)} · ${pcsText(0)}"
    return pcsPerBox.groupingBy { it }.eachCount().toSortedMap().map { (pcs, n) -> "${boxText(n)} × ${pcsText(pcs)}" }.joinToString("\n")
}

// ---------------------------------------------------------------- khung màn hình

/** Thanh tiêu đề: nền trắng (kéo dài sau thanh trạng thái), cao 64 dp, tiêu đề Bold 22, kẻ #DCE5E8 dưới cùng. */
@Composable
fun SanovaTopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = Spacing.lg, end = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(SanovaIcons.Back, contentDescription = stringResource(R.string.common_back), tint = SanovaColors.OnSurface)
                    }
                    Spacer(Modifier.width(Spacing.sm))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = SanovaColors.OnSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = Spacing.sm),
                )
                actions()
            }
            HorizontalDivider(thickness = 1.dp, color = SanovaColors.OutlineVariant)
        }
    }
}

/** Nút icon trên thanh tiêu đề (chuông, tải dữ liệu, bộ lọc…), icon màu chữ chính. */
@Composable
fun TopBarIcon(icon: ImageVector, contentDescription: String, onClick: () -> Unit, enabled: Boolean = true, iconSize: Dp = 24.dp,
    badge: (@Composable BoxScope.() -> Unit)? = null) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Box {
            Icon(icon, contentDescription = contentDescription, tint = SanovaColors.OnSurface, modifier = Modifier.size(iconSize))
            badge?.invoke(this)
        }
    }
}

/** Badge số trên icon (ví dụ thông báo chưa đọc): nền đỏ #BF3044, viền trắng, chữ Bold 11 trắng; quá 99 hiện "99+". */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 18.dp).widthIn(min = 18.dp)
            .background(SanovaColors.Error, CircleShape)
            .border(1.5.dp, SanovaColors.Surface, CircleShape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else count.toString(), color = Color.White, maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp))
    }
}

/** Hành động dạng chữ trên thanh tiêu đề (ví dụ "Đọc tất cả"). */
@Composable
fun TopBarTextAction(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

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
        topBar = { SanovaTopBar(title, onBack, actions) },
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        bottomBar = bottomBar,
        content = content,
    )
}

// ---------------------------------------------------------------- nút

private val ButtonShape = RoundedCornerShape(8.dp)
private val ButtonHeight = 56.dp

/** Nút chính: nền #007F79, cao 56, bo 8, chữ Bold 14. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false,
    icon: ImageVector? = null) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.heightIn(min = ButtonHeight),
        shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = SanovaColors.Primary, contentColor = SanovaColors.OnPrimary),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        } else {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(Spacing.sm))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

/** Nút phụ: nền trắng, viền 1 dp #637580, chữ teal Bold 14. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = ButtonHeight),
        shape = ButtonShape,
        border = BorderStroke(1.dp, if (enabled) SanovaColors.Outline else SanovaColors.OutlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = SanovaColors.Surface, contentColor = SanovaColors.Primary),
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(Spacing.md))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** Nút nền xám nhạt (#F5F7F8), chữ teal — "Bỏ thay đổi" trong D02. */
@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = ButtonHeight),
        shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = SanovaColors.Background, contentColor = SanovaColors.Primary),
        elevation = null,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = TextAlign.Center) }
}

/** Liên kết dạng chữ teal Bold 14 cao 56 (ví dụ "Xem phiếu trên thiết bị"). */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = ButtonHeight), shape = ButtonShape) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
    }
}

/** Vùng nút cố định dưới: nền trắng, kẻ trên #DCE5E8, lề 16/12, nút cao 56. Tránh bị bàn phím/thanh hệ thống che. */
@Composable
fun BottomActions(
    primaryText: String,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
    loading: Boolean = false,
    hint: String? = null,
    secondaryWeight: Float = 1f,
) {
    BottomBarSurface {
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(Spacing.sm))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (secondaryText != null && onSecondary != null) {
                SecondaryButton(secondaryText, onSecondary, Modifier.weight(secondaryWeight), enabled = !loading)
            }
            PrimaryButton(primaryText, onPrimary, Modifier.weight(1f), enabled = primaryEnabled, loading = loading)
        }
    }
}

/** Nền vùng nút dưới (dùng khi cần bố trí nút khác hai nút chuẩn). */
@Composable
fun BottomBarSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            HorizontalDivider(thickness = 1.dp, color = SanovaColors.OutlineVariant)
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md), content = content)
        }
    }
}

// ---------------------------------------------------------------- thẻ và thông tin

private val CardShape = RoundedCornerShape(12.dp)
private val CardPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md)

/** Thẻ trắng bo 12, viền 1 dp #DCE5E8 (đang chọn: viền teal). */
@Composable
fun SanovaCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    contentPadding: PaddingValues = CardPadding,
    containerColor: Color = SanovaColors.Surface,
    border: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val stroke = if (border) BorderStroke(1.dp, if (selected) SanovaColors.Primary else SanovaColors.OutlineVariant) else null
    Surface(
        modifier = modifier.fillMaxWidth().let { m ->
            when {
                onLongClick != null -> m.clip(CardShape).combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
                onClick != null -> m.clip(CardShape).clickable(onClick = onClick)
                else -> m
            }
        },
        shape = CardShape,
        color = containerColor,
        border = stroke,
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

/** Thẻ thông tin dạng nhãn – giá trị (đệm 16/10, mỗi dòng 32 dp). */
@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    SanovaCard(modifier, contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = 10.dp), content = content)
}

/** Một dòng nhãn (R14 #5D707A) – giá trị (Bold 14), hai cột bằng nhau, cao tối thiểu 32 dp. */
@Composable
fun KeyValue(label: String, value: String, emphasis: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1f).padding(end = Spacing.sm), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
        // Mockup dùng Bold 14 cho mọi giá trị (kể cả tổng lượng); [emphasis] giữ lại để tương thích lời gọi cũ.
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Spacing.xs, bottom = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface, modifier = Modifier.weight(1f, fill = trailing == null))
        trailing?.invoke()
    }
}

// ---------------------------------------------------------------- trạng thái

data class StatusVisual(val label: String, val container: Color, val content: Color)

@Composable
fun statusVisual(status: String, transport: String? = null): StatusVisual {
    val neutral = SanovaColors.NeutralContainer
    if (status == BusinessStatus.PENDING_SYNC.name) when (transport) {
        TransportState.UNKNOWN_RESULT.name -> return StatusVisual(stringResource(R.string.status_unknown), neutral, SanovaColors.OnSurface)
        TransportState.SENDING.name -> return StatusVisual(stringResource(R.string.status_sending), neutral, SanovaColors.OnSurface)
        TransportState.BLOCKED.name -> return StatusVisual(stringResource(R.string.status_blocked), neutral, SanovaColors.OnSurface)
        TransportState.RETRY_WAIT.name -> return StatusVisual(stringResource(R.string.status_waiting), neutral, SanovaColors.OnSurface)
    }
    return when (status) {
        BusinessStatus.DRAFT.name -> StatusVisual(stringResource(R.string.status_draft), neutral, SanovaColors.OnSurfaceVariant)
        BusinessStatus.PENDING_SYNC.name -> StatusVisual(stringResource(R.string.status_pending), neutral, SanovaColors.OnSurface)
        BusinessStatus.SYNCED.name -> StatusVisual(stringResource(R.string.status_synced), SanovaColors.PrimaryContainer, SanovaColors.OnPrimaryContainer)
        else -> StatusVisual(stringResource(R.string.status_needs_action), neutral, SanovaColors.OnSurface)
    }
}

/** Badge trạng thái: cao 28, bo 6, chữ Bold 12; nền xám #EEF2F4, riêng "Đã đồng bộ" nền mint. */
@Composable
fun StatusBadge(status: String, transport: String? = null) {
    val v = statusVisual(status, transport)
    Pill(v.label, v.container, v.content)
}

/** Nhãn nhỏ nền màu (badge), dùng chung cho trạng thái và loại phiếu. */
@Composable
fun Pill(text: String, container: Color = SanovaColors.NeutralContainer, content: Color = SanovaColors.OnSurface, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 28.dp).background(container, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1) }
}

enum class BannerKind { INFO, OFFLINE, WARNING, ERROR, SUCCESS }

/**
 * Banner bo 8: "thành công" nền mint #E3F4F1 (icon dấu tích), các loại khác nền xám #EEF2F4.
 * Icon 24 dp, cách chữ 12 dp; tiêu đề Bold 14; nội dung 12 sp (ngoại tuyến: 14 sp #5D707A như M003/M006).
 */
@Composable
fun Banner(kind: BannerKind, title: String, message: String? = null, modifier: Modifier = Modifier, actionText: String? = null,
    onAction: (() -> Unit)? = null, icon: ImageVector? = null) {
    val success = kind == BannerKind.SUCCESS
    val bg = if (success) SanovaColors.PrimaryContainer else SanovaColors.NeutralContainer
    val fg = if (success) SanovaColors.OnPrimaryContainer else SanovaColors.OnSurface
    val shownIcon = icon ?: when (kind) {
        BannerKind.SUCCESS -> SanovaIcons.CheckCircle
        BannerKind.OFFLINE -> SanovaIcons.WifiOff
        BannerKind.INFO -> SanovaIcons.Refresh
        BannerKind.WARNING, BannerKind.ERROR -> SanovaIcons.Warning
    }
    val iconTint = when (kind) {
        BannerKind.SUCCESS -> SanovaColors.OnPrimaryContainer
        BannerKind.OFFLINE, BannerKind.INFO -> SanovaColors.OnSurfaceVariant
        else -> SanovaColors.OnSurface
    }
    Surface(color = bg, shape = RoundedCornerShape(8.dp), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = Spacing.md, end = Spacing.lg, top = Spacing.md, bottom = Spacing.md), verticalAlignment = Alignment.Top) {
            Icon(shownIcon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg)
                if (message != null) {
                    Spacer(Modifier.height(2.dp))
                    if (kind == BannerKind.OFFLINE) Text(message, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                    else Text(message, style = MaterialTheme.typography.bodySmall, color = fg)
                }
                if (actionText != null && onAction != null) {
                    TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 0.dp)) {
                        Text(actionText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/** M006/M012: "Ngoại tuyến · Dùng dữ liệu trên máy" / "Dữ liệu lúc 09:18 · 13/11/2026." */
@Composable
fun OfflineBanner(modifier: Modifier = Modifier, savedAt: Long? = null) {
    Banner(BannerKind.OFFLINE, stringResource(R.string.offline_data_title),
        if (savedAt != null) stringResource(R.string.offline_data_message, Fmt.dateTime(savedAt)) else stringResource(R.string.offline_message), modifier)
}

/**
 * Kết quả nhận diện (M027/M028): nền mint, icon teal, tiêu đề Bold 14 #005F5B và các dòng chi tiết R12 (cách nhau 8 dp).
 * [success] = false: nền xám, chữ #173542 (M039/M082).
 */
@Composable
fun ResultBanner(icon: ImageVector, title: String, lines: List<String>, modifier: Modifier = Modifier, success: Boolean = true) {
    val fg = if (success) SanovaColors.OnPrimaryContainer else SanovaColors.OnSurface
    Surface(color = if (success) SanovaColors.PrimaryContainer else SanovaColors.NeutralContainer, shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = Spacing.md, end = Spacing.lg, top = Spacing.md, bottom = Spacing.lg), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg)
                lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = fg) }
            }
        }
    }
}

/** "Dữ liệu tải lúc 09:18 · 13/11/2026" — R12 #5D707A. */
@Composable
fun DataStamp(savedAt: Long?, modifier: Modifier = Modifier) {
    Text(
        if (savedAt != null) stringResource(R.string.data_loaded_at, Fmt.dateTime(savedAt)) else stringResource(R.string.data_none),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier,
    )
}

/** Trạng thái rỗng căn giữa (M004, M017): icon #5D707A, tiêu đề Bold 16, nội dung R14 #5D707A. */
@Composable
fun EmptyState(icon: ImageVector, title: String, message: String?, modifier: Modifier = Modifier, actionText: String? = null,
    onAction: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(32.dp))
        Spacer(Modifier.size(Spacing.lg))
        Text(title, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.size(Spacing.sm))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (actionText != null && onAction != null) {
            Spacer(Modifier.size(Spacing.xl))
            SecondaryButton(actionText, onAction, Modifier.widthIn(min = 252.dp))
        }
    }
}

/** Không có kết quả (M050, M122; M083 dùng icon quét): icon 48 dp ở giữa, tiêu đề Bold 20 và nội dung căn trái. */
@Composable
fun NoResults(title: String, message: String?, modifier: Modifier = Modifier, icon: ImageVector = SanovaIcons.Search) {
    Column(modifier.fillMaxWidth().padding(top = Spacing.xl)) {
        Icon(icon, contentDescription = null, tint = SanovaColors.OnSurfaceVariant,
            modifier = Modifier.size(48.dp).align(Alignment.CenterHorizontally))
        Spacer(Modifier.size(Spacing.xl))
        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize * (20f / 22f)),
            color = SanovaColors.OnSurface)
        if (message != null) {
            Spacer(Modifier.size(Spacing.sm))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
        }
    }
}

/** Đang tải (M007): thẻ có tiêu đề Bold 16 và thanh tiến trình teal trên nền #EEF2F4. */
@Composable
fun LoadingBlock(text: String, modifier: Modifier = Modifier) {
    SanovaCard(modifier) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
        Spacer(Modifier.size(Spacing.md))
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = SanovaColors.Primary,
            trackColor = SanovaColors.NeutralContainer,
        )
        Spacer(Modifier.size(Spacing.xs))
    }
}

/** Dòng điều hướng (M002 "Tra cứu hàng", M005): icon teal 24, tiêu đề Bold 16, phụ đề R14, mũi tên phải. Cao 78 dp. */
@Composable
fun NavRow(title: String, subtitle: String?, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SanovaCard(modifier, onClick = onClick, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.md, top = Spacing.md, bottom = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 54.dp)) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(Spacing.md))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                if (subtitle != null) {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                }
            }
            Icon(SanovaIcons.ChevronRight, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
        }
    }
}

// ---------------------------------------------------------------- trường nhập

private val FieldShape = RoundedCornerShape(8.dp)

/** Nhãn phía trên ô nhập: Bold 14 #173542, bắt buộc thêm " *". */
@Composable
fun FieldLabel(label: String, required: Boolean = false, modifier: Modifier = Modifier) {
    Text(if (required) "$label *" else label, style = MaterialTheme.typography.labelLarge, color = SanovaColors.OnSurface, modifier = modifier)
}

/** Dòng lỗi/ghi chú dưới ô nhập. */
@Composable
private fun FieldSupport(error: String?, supporting: String?) {
    val text = error ?: supporting ?: return
    Spacer(Modifier.height(Spacing.xs))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (error != null) SanovaColors.Error else SanovaColors.OnSurfaceVariant)
}

/** Khung ô nhập: cao 56, bo 8, viền 1 dp #637580 (lỗi: #BF3044; đang nhập: teal 2 dp), nền trắng hoặc xám khi chỉ đọc. */
@Composable
fun FieldFrame(
    modifier: Modifier = Modifier,
    error: Boolean = false,
    focused: Boolean = false,
    filled: Boolean = false,
    enabled: Boolean = true,
    minHeight: Dp = 56.dp,
    shape: androidx.compose.ui.graphics.Shape = FieldShape,
    borderColor: Color = SanovaColors.Outline,
    trailing: @Composable (() -> Unit)? = null,
    /** Lề phải của vùng icon cuối: 12 cho icon 24 dp; 0 khi icon là nút 48 dp (icon vẫn cách mép 12). */
    trailingPadding: Dp = Spacing.md,
    contentAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable BoxScope.() -> Unit,
) {
    val stroke = when {
        error -> BorderStroke(1.dp, SanovaColors.Error)
        focused -> BorderStroke(2.dp, SanovaColors.Primary)
        else -> BorderStroke(1.dp, borderColor)
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = minHeight)
            .background(if (filled || !enabled) SanovaColors.NeutralContainer else SanovaColors.Surface, shape)
            .border(stroke, shape)
            .padding(start = Spacing.lg, end = if (trailing != null) trailingPadding else Spacing.lg),
        verticalAlignment = contentAlignment,
    ) {
        Box(Modifier.weight(1f).padding(vertical = Spacing.md), content = content)
        if (trailing != null) {
            Spacer(Modifier.width(Spacing.sm))
            Box(contentAlignment = Alignment.Center) { trailing() }
        }
    }
}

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
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    showLabel: Boolean = true,
    trailingPadding: Dp = Spacing.md,
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier.fillMaxWidth()) {
        if (showLabel) {
            FieldLabel(label, required)
            Spacer(Modifier.height(Spacing.sm))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().let { m -> focusRequester?.let { m.focusRequester(it) } ?: m }.semantics {
                contentDescription = label
                if (error != null) this.error(error)
            },
            enabled = enabled,
            readOnly = readOnly,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else minLines,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = if (enabled) SanovaColors.OnSurface else SanovaColors.OnSurfaceVariant),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interaction,
            cursorBrush = SolidColor(SanovaColors.Primary),
            decorationBox = { inner ->
                FieldFrame(
                    error = error != null,
                    focused = focused && !readOnly,
                    filled = readOnly,
                    enabled = enabled,
                    minHeight = if (singleLine) 56.dp else 112.dp,
                    trailing = trailing,
                    trailingPadding = trailingPadding,
                    contentAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = SanovaColors.Outline, maxLines = if (singleLine) 1 else Int.MAX_VALUE)
                    }
                    inner()
                }
            },
        )
        FieldSupport(error, supporting)
    }
}

/** Ô tìm kiếm (M051/M060): nền trắng, viền #DCE5E8, bo 10, cao 48; kính lúp #637580 bên trái, gợi ý R12 #637580; nút quét QR bên phải. */
@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onScan: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = SanovaColors.OnSurface),
        cursorBrush = SolidColor(SanovaColors.Primary),
        modifier = modifier.semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).background(SanovaColors.Surface, shape).border(1.dp, SanovaColors.OutlineVariant, shape)
                    .padding(start = Spacing.md, end = if (onScan != null) 0.dp else Spacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(SanovaIcons.SearchField, contentDescription = null, tint = SanovaColors.Outline, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(Spacing.sm))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodySmall, color = SanovaColors.Outline, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    inner()
                }
                if (onScan != null) IconButton(onClick = onScan, modifier = Modifier.size(48.dp)) {
                    Icon(SanovaIcons.QrScanSearch, contentDescription = stringResource(R.string.cd_scan_box), tint = SanovaColors.OnSurface)
                }
            }
        },
    )
}

/** Ô số nguyên: chỉ nhận chữ số; kiểm tra phạm vi ở ViewModel (dán dữ liệu cũng được lọc). */
@Composable
fun NumberInput(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null,
    supporting: String? = null, required: Boolean = false, enabled: Boolean = true) {
    TextInput(label, value, { v -> onValueChange(v.filter { it.isDigit() }.take(6)) }, modifier, error, supporting, required,
        keyboardType = KeyboardType.Number, enabled = enabled)
}

private const val PACK_OTHER = "other"

/**
 * Ô quy cách (PCS/box) dùng chung cho mọi nghiệp vụ: gõ thẳng số vào ô, hoặc chạm mũi tên để chọn nhanh 48 / 50 PCS/box
 * ([PackSizes.common]); "Nhập số khác" xóa giá trị chọn nhanh rồi đưa con trỏ vào ô để gõ. Màn gọi kiểm tra giới hạn bằng [PackSizes.parse].
 */
@Composable
fun PackSizeField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null,
    required: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    var typeOther by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val quick = PackSizes.common.any { "$it" == value }
    TextInput(label, value, { v -> onValueChange(v.filter { it.isDigit() }.take(5)) }, modifier, error,
        supporting = stringResource(R.string.pack_size_hint), required = required, keyboardType = KeyboardType.Number,
        focusRequester = focus, trailingPadding = 0.dp,
        trailing = {
            IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
                Icon(SanovaIcons.ChevronDown, contentDescription = stringResource(R.string.common_select_label, label), tint = SanovaColors.OnSurface)
            }
        })
    // Đợi bảng chọn đóng hẳn rồi mới đưa con trỏ vào ô: khi bảng còn mở, ô nhập không nhận được tiêu điểm.
    LaunchedEffect(typeOther) {
        if (typeOther == 0) return@LaunchedEffect
        delay(200)
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    if (open) SelectorSheet(label,
        PackSizes.common.map { SelectorOption("$it", stringResource(R.string.pack_size_option, it)) } +
            SelectorOption(PACK_OTHER, stringResource(R.string.pack_size_other), stringResource(R.string.pack_size_other_hint)),
        if (quick) value else if (value.isNotEmpty()) PACK_OTHER else null,
        { o ->
            open = false
            if (o.id == PACK_OTHER) {
                if (quick) onValueChange("")
                typeOther++
            } else onValueChange(o.id)
        },
        { open = false }, searchable = false)
}

/** Ô chọn từ danh mục (không cho gõ tự do): giá trị R16, mũi tên xuống bên phải. */
@Composable
fun SelectorField(label: String, value: String?, onClick: () -> Unit, modifier: Modifier = Modifier, error: String? = null,
    supporting: String? = null, required: Boolean = false, enabled: Boolean = true, placeholder: String? = null,
    trailingIcon: ImageVector = SanovaIcons.ChevronDown, showLabel: Boolean = true,
    /** Icon cuối là một nút riêng (ví dụ quét QR trong ô "Sản phẩm" M036) thay vì chỉ trang trí. */
    onTrailingClick: (() -> Unit)? = null, trailingDescription: String? = null, readOnlyStyle: Boolean = false) {
    val desc = stringResource(R.string.common_select_label, label)
    Column(modifier.fillMaxWidth()) {
        if (showLabel) {
            FieldLabel(label, required)
            Spacer(Modifier.height(Spacing.sm))
        }
        FieldFrame(
            modifier = Modifier.clip(FieldShape).clickable(enabled = enabled, role = Role.DropdownList, onClick = onClick)
                .semantics { contentDescription = listOfNotNull(desc, value).joinToString(": "); if (error != null) this.error(error) },
            error = error != null,
            enabled = enabled,
            filled = readOnlyStyle,
            trailingPadding = if (onTrailingClick != null) 0.dp else Spacing.md,
            trailing = {
                if (onTrailingClick != null) {
                    IconButton(onClick = onTrailingClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
                        Icon(trailingIcon, contentDescription = trailingDescription, tint = SanovaColors.OnSurface, modifier = Modifier.size(24.dp))
                    }
                } else {
                    Icon(trailingIcon, contentDescription = null, tint = SanovaColors.OnSurface, modifier = Modifier.size(24.dp))
                }
            },
        ) {
            if (value.isNullOrEmpty()) {
                if (placeholder != null) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = SanovaColors.Outline, maxLines = 1)
            } else {
                Text(value, style = MaterialTheme.typography.bodyLarge, color = SanovaColors.OnSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        FieldSupport(error, supporting)
    }
}

@Composable
fun DateInput(label: String, date: LocalDate?, onChange: (LocalDate) -> Unit, modifier: Modifier = Modifier, error: String? = null,
    required: Boolean = false, maxDate: LocalDate? = null, minDate: LocalDate? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    SelectorField(label, date?.let { Fmt.date(it) }, onClick = { open = true }, modifier = modifier, error = error, required = required,
        trailingIcon = SanovaIcons.Calendar)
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
                }) { Text(stringResource(R.string.common_select), style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.common_cancel), style = MaterialTheme.typography.labelLarge) } },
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
            Text(title, style = MaterialTheme.typography.titleLarge, color = SanovaColors.OnSurface)
            if (searchable) {
                Spacer(Modifier.size(Spacing.md))
                TextInput(stringResource(R.string.common_search), query, { query = it }, showLabel = false,
                    placeholder = stringResource(R.string.common_search),
                    trailing = { Icon(SanovaIcons.SearchField, null, tint = SanovaColors.Outline, modifier = Modifier.size(24.dp)) })
            }
            val q = query.trim().lowercase()
            LazyColumn(Modifier.padding(vertical = Spacing.sm)) {
                items(options.filter { q.isEmpty() || it.search.lowercase().contains(q) || it.title.lowercase().contains(q) }, key = { it.id }) { o ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(o.id == selectedId, enabled = o.enabled, role = Role.RadioButton) { onSelect(o) }
                            .padding(vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(o.title, style = MaterialTheme.typography.bodyLarge,
                                color = if (o.enabled) SanovaColors.OnSurface else SanovaColors.OnSurfaceVariant)
                            val sub = listOfNotNull(o.subtitle, o.reason).joinToString(" · ")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                        }
                        if (o.id == selectedId) Icon(SanovaIcons.Check, contentDescription = stringResource(R.string.common_selected), tint = SanovaColors.Primary)
                    }
                    HorizontalDivider(color = SanovaColors.OutlineVariant)
                }
            }
            Spacer(Modifier.size(Spacing.xl))
        }
    }
}

// ---------------------------------------------------------------- chọn

/** Checkbox 24 dp bo 4: chọn = nền teal + dấu tích trắng; chưa chọn = nền trắng, viền #637580. */
@Composable
fun SanovaCheckbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val shape = RoundedCornerShape(4.dp)
    val toggle = if (onCheckedChange != null) Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange) else Modifier
    Box(
        modifier.size(48.dp).then(toggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(24.dp).alpha(if (enabled) 1f else 0.38f)
                .background(if (checked) SanovaColors.Primary else SanovaColors.Surface, shape)
                .border(1.dp, if (checked) SanovaColors.Primary else SanovaColors.Outline, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(SanovaIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

/** Chip dạng viên thuốc cao 32: đang chọn nền mint chữ teal; chưa chọn nền trắng, viền #DCE5E8, chữ #637580. Chữ Bold 11. */
@Composable
fun SanovaChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = CircleShape
    Box(
        modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.heightIn(min = 32.dp)
                .background(if (selected) SanovaColors.PrimaryContainer else SanovaColors.Surface, shape)
                .then(if (selected) Modifier else Modifier.border(1.dp, SanovaColors.OutlineVariant, shape))
                .padding(horizontal = 20.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = MaterialTheme.typography.labelSmall, color = if (selected) SanovaColors.Primary else SanovaColors.Outline, maxLines = 1)
        }
    }
}

/** Chip phân đoạn cỡ lớn (M014): cao 48, chọn = nền mint chữ Bold 14 #005F5B; chưa chọn = viền #637580, chữ R14 #5D707A. */
@Composable
fun SegmentChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).clip(CircleShape)
            .background(if (selected) SanovaColors.PrimaryContainer else SanovaColors.Surface)
            .then(if (selected) Modifier else Modifier.border(1.dp, SanovaColors.Outline, CircleShape))
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = Spacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = if (selected) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            color = if (selected) SanovaColors.OnPrimaryContainer else SanovaColors.OnSurfaceVariant, maxLines = 1)
    }
}

/**
 * Nút mở bộ lọc 48 × 48: chưa lọc = nền trắng viền #637580 (M014); đang lọc = nền mint viền teal, icon teal và
 * badge số nhóm lọc (M051).
 */
@Composable
fun FilterIconButton(activeCount: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val active = activeCount > 0
    val shape = RoundedCornerShape(if (active) 12.dp else 8.dp)
    val cd = stringResource(R.string.cd_open_filter)
    Box(modifier.size(48.dp)) {
        Box(
            Modifier.matchParentSize().clip(shape)
                .background(if (active) SanovaColors.PrimaryContainer else SanovaColors.Surface)
                .border(1.dp, if (active) SanovaColors.Primary else SanovaColors.Outline, shape)
                .clickable(role = Role.Button, onClickLabel = cd, onClick = onClick)
                .semantics { contentDescription = if (active) "$cd ($activeCount)" else cd },
            contentAlignment = Alignment.Center,
        ) {
            Icon(SanovaIcons.Filter, contentDescription = null, tint = if (active) SanovaColors.Primary else SanovaColors.OnSurface, modifier = Modifier.size(24.dp))
        }
        if (active) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(20.dp)
                    .background(SanovaColors.Primary, CircleShape).border(2.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("$activeCount", style = MaterialTheme.typography.labelSmall, color = Color.White) }
        }
    }
}

/** Chip điều kiện lọc đang áp dụng (M018 "Jane · NV02 ×"): nền mint, chữ Bold 12, nút xóa. */
@Composable
fun RemovableChip(text: String, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val cd = stringResource(R.string.filter_remove, text)
    Row(
        modifier.heightIn(min = 32.dp).clip(CircleShape).background(SanovaColors.PrimaryContainer)
            .clickable(role = Role.Button, onClickLabel = cd, onClick = onRemove)
            .semantics(mergeDescendants = true) { contentDescription = cd }
            .padding(start = Spacing.md, end = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = SanovaColors.OnSurface, maxLines = 1)
        Spacer(Modifier.width(Spacing.sm))
        Icon(SanovaIcons.Close, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

/** Một dòng của bộ lọc (D03–D08): icon xám, nhãn, ô chọn; lựa chọn có id null = "Tất cả". */
/**
 * Giá trị "Tất cả" chọn được trong bộ lọc: không giới hạn theo mục đó và hiện mọi dữ liệu của mục
 * (ví dụ Kệ = Tất cả ở Tra cứu → lưới vị trí của mọi kệ). Khác ô trống (chưa chọn gì).
 */
const val FILTER_ALL = "*"

/** Giá trị dùng để lọc: null khi ô trống hoặc khi chọn "Tất cả". */
fun String?.filterValue(): String? = this?.takeIf { it != FILTER_ALL }

/** Nhãn chip cho mục đang chọn "Tất cả", ví dụ "Kệ: Tất cả". */
@Composable
fun allChip(fieldLabel: Int): String = stringResource(R.string.filter_chip_all, stringResource(fieldLabel))

data class FilterField(val key: String, val icon: ImageVector, val label: String, val options: List<SelectorOption>, val fieldWidth: Dp = 192.dp,
    @param:DrawableRes val image: Int? = null)

/**
 * Bộ lọc dạng sheet (D03–D08): tiêu đề Bold 18 + nút đóng; mỗi dòng icon #637580 – nhãn R14 #637580 – ô chọn nền #F5F7F8
 * cao 40 viền #DCE5E8; nút "Đặt lại" (viền, icon phễu) và "Áp dụng (n)". Giá trị chỉ áp dụng khi bấm "Áp dụng".
 */
@Composable
fun FilterSheet(
    title: String,
    fields: List<FilterField>,
    values: Map<String, String?>,
    onApply: (Map<String, String?>) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(values) { mutableStateOf(values) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = SanovaColors.Surface, dragHandle = null) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.lg, bottom = Spacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize * (18f / 22f)),
                    color = SanovaColors.OnSurface, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(SanovaIcons.Close, contentDescription = stringResource(R.string.common_close), tint = SanovaColors.OnSurface)
                }
            }
            Spacer(Modifier.height(Spacing.sm))
            fields.forEach { f ->
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(end = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (f.image != null) Image(painterResource(f.image), contentDescription = null, modifier = Modifier.size(20.dp), contentScale = ContentScale.Fit)
                    else Icon(f.icon, contentDescription = null, tint = SanovaColors.Outline, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Spacing.md))
                    Text(f.label, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.Outline, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Spacing.sm))
                    FilterDropdown(f, draft[f.key]) { draft = draft + (f.key to it) }
                }
            }
            Spacer(Modifier.height(Spacing.lg))
            Row(Modifier.fillMaxWidth().padding(end = Spacing.sm), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { draft = draft.mapValues { null } },
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 120.dp),
                    shape = ButtonShape,
                    border = BorderStroke(1.dp, SanovaColors.OutlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = SanovaColors.Surface, contentColor = SanovaColors.OnSurface),
                ) {
                    Icon(SanovaIcons.Filter, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(Spacing.md))
                    Text(stringResource(R.string.common_reset), style = MaterialTheme.typography.labelLarge)
                }
                val n = draft.values.count { it != null }
                Button(
                    onClick = { onApply(draft) },
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 156.dp),
                    shape = ButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = SanovaColors.Primary, contentColor = SanovaColors.OnPrimary),
                ) {
                    Text(if (n > 0) stringResource(R.string.filter_apply_count, n) else stringResource(R.string.common_apply), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun FilterDropdown(f: FilterField, selectedId: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    // Ô trống khi chưa chọn; "Tất cả" là một lựa chọn thật; còn lại hiện đúng mục đã chọn.
    val current = when (selectedId) {
        null -> ""
        FILTER_ALL -> stringResource(R.string.filter_all)
        else -> f.options.firstOrNull { it.id == selectedId }?.title ?: ""
    }
    Box(Modifier.width(f.fieldWidth)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(shape).background(SanovaColors.Background).border(1.dp, SanovaColors.OutlineVariant, shape)
                .clickable(role = Role.DropdownList) { open = true }.semantics { contentDescription = if (current.isEmpty()) f.label else "${f.label}: $current" }
                .padding(start = Spacing.md, end = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            Icon(SanovaIcons.ChevronDown, contentDescription = null, tint = SanovaColors.Outline, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = SanovaColors.Surface) {
            DropdownMenuItem(text = { Text(stringResource(R.string.filter_all), style = MaterialTheme.typography.bodyMedium) }, onClick = { open = false; onSelect(FILTER_ALL) })
            f.options.forEach { o ->
                DropdownMenuItem(
                    text = { Text(o.title, style = MaterialTheme.typography.bodyMedium) },
                    onClick = { open = false; onSelect(o.id) },
                    enabled = o.enabled,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- hộp thoại

/**
 * Khung hộp thoại D01/D02: rộng gần hết màn (lề 8), bo 24, viền #DCE5E8, tiêu đề Bold 22.
 * Lề trên/dưới 24 để hộp thoại dài (xác nhận phiếu nhiều box) không chạm mép màn hình.
 */
@Composable
fun SanovaDialog(onDismiss: () -> Unit, title: String, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(horizontal = Spacing.sm, vertical = Spacing.xl),
            shape = RoundedCornerShape(24.dp),
            color = SanovaColors.Surface,
            border = BorderStroke(1.dp, SanovaColors.OutlineVariant),
        ) {
            Column(Modifier.padding(start = Spacing.sm, end = Spacing.sm, top = 22.dp, bottom = 20.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = SanovaColors.OnSurface, modifier = Modifier.padding(horizontal = Spacing.sm))
                content()
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, message: String, confirmText: String, onConfirm: () -> Unit, onDismiss: () -> Unit, dismissText: String? = null,
    destructive: Boolean = false) {
    SanovaDialog(onDismiss, title) {
        Spacer(Modifier.height(Spacing.xl))
        Text(message, style = MaterialTheme.typography.bodyLarge, color = SanovaColors.OnSurface, modifier = Modifier.padding(horizontal = Spacing.sm))
        Spacer(Modifier.height(Spacing.xxl))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SecondaryButton(dismissText ?: stringResource(R.string.common_cancel), onDismiss, Modifier.weight(1f))
            if (destructive) {
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).heightIn(min = ButtonHeight),
                    shape = ButtonShape,
                    colors = ButtonDefaults.buttonColors(containerColor = SanovaColors.Error, contentColor = Color.White),
                ) { Text(confirmText, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
            } else {
                PrimaryButton(confirmText, onConfirm, Modifier.weight(1f))
            }
        }
    }
}

/** Một box trong hộp thoại xác nhận phiếu: mã box, mã sản phẩm, vị trí "T001 / Tầng 1", số PCS. */
data class ConfirmBox(val code: String, val productCode: String, val location: String?, val pcs: Int)

/**
 * Hộp thoại xác nhận trước khi lưu phiếu xuất, phiếu điều chuyển hoặc sinh chi tiết nhập kho: toàn bộ thông tin đã nhập và
 * danh sách box để nhân viên soát lại; chỉ khi bấm nút xác nhận mới thực hiện. Phần thông tin cuộn được khi phiếu dài,
 * hai nút luôn nằm ở đáy hộp thoại.
 */
@Composable
fun ReceiptConfirmDialog(
    title: String,
    message: String,
    fields: List<Pair<String, String>>,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    boxes: List<ConfirmBox> = emptyList(),
) {
    SanovaDialog(onDismiss, title) {
        Spacer(Modifier.height(Spacing.sm))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant, modifier = Modifier.padding(horizontal = Spacing.sm))
        Spacer(Modifier.height(Spacing.lg))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            InfoCard { fields.forEach { (label, value) -> KeyValue(label, value) } }
            if (boxes.isNotEmpty()) {
                Text(stringResource(R.string.confirm_boxes_title, boxes.size), style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface,
                    modifier = Modifier.padding(start = Spacing.sm, top = Spacing.lg, bottom = Spacing.sm))
                SanovaCard(contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.xs)) {
                    boxes.forEachIndexed { i, b ->
                        if (i > 0) HorizontalDivider(thickness = 1.dp, color = SanovaColors.OutlineVariant)
                        Row(Modifier.fillMaxWidth().padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = Spacing.sm)) {
                                Text(b.code, style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface)
                                Text(listOfNotNull(b.productCode, b.location).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                                    color = SanovaColors.OnSurfaceVariant)
                            }
                            Text(pcsText(b.pcs), style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(Spacing.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SecondaryButton(stringResource(R.string.confirm_check_again), onDismiss, Modifier.weight(1f))
            PrimaryButton(confirmText, onConfirm, Modifier.weight(1f))
        }
    }
}

/** D02: rời trang khi còn thay đổi: Tiếp tục sửa / Lưu nháp / Bỏ thay đổi. */
@Composable
fun UnsavedChangesDialog(onKeepEditing: () -> Unit, onSaveDraft: () -> Unit, onDiscard: () -> Unit) {
    SanovaDialog(onKeepEditing, stringResource(R.string.unsaved_title)) {
        Spacer(Modifier.height(43.dp))
        Text(stringResource(R.string.unsaved_message), style = MaterialTheme.typography.bodyLarge, color = SanovaColors.OnSurface,
            modifier = Modifier.padding(horizontal = Spacing.sm))
        Spacer(Modifier.height(Spacing.xxl))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton(stringResource(R.string.unsaved_keep), onKeepEditing, Modifier.fillMaxWidth())
            PrimaryButton(stringResource(R.string.unsaved_save_draft), onSaveDraft, Modifier.fillMaxWidth())
            TonalButton(stringResource(R.string.unsaved_discard), onDiscard, Modifier.fillMaxWidth())
        }
    }
}

// ---------------------------------------------------------------- bước

/** Chỉ báo bước (M036/M040): mỗi bước chiếm một nửa chiều rộng; vòng tròn 24 dp. */
@Composable
fun StepIndicator(steps: List<String>, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, label ->
            val reached = i <= current
            val now = i == current
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(24.dp).background(if (reached) SanovaColors.Primary else SanovaColors.NeutralContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", style = if (reached) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                        color = if (reached) Color.White else SanovaColors.OnSurfaceVariant)
                }
                Spacer(Modifier.width(6.dp))
                Text(label, style = if (now) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                    color = if (now) SanovaColors.OnPrimaryContainer else SanovaColors.OnSurfaceVariant)
            }
        }
    }
}

// ---------------------------------------------------------------- icon box theo mùi (hình thùng + dấu nhận diện mặt trước)

private val scentAccent = mapOf(
    "LEMONGRASS" to Color(0xFF5E8C31), "PEACH" to Color(0xFFD9774B), "OCEAN" to Color(0xFF2F78A8), "LAVENDER" to Color(0xFF7A629C),
    "VANI" to Color(0xFFB08A3E), "MELON" to Color(0xFF4F9A6E), "GENTLEMAN" to Color(0xFF3B4C63), "MOTION" to Color(0xFFB2463F),
)

/** Ảnh box 3D theo mùi (thư mục Icon_New), theo mã sản phẩm chuẩn. */
private val scentBoxImage = mapOf(
    "GENTLEMAN" to R.drawable.ic_box_gentleman,
    "LAVENDER" to R.drawable.ic_box_lavender,
    "LEMONGRASS" to R.drawable.ic_box_lemongrass,
    "MELON" to R.drawable.ic_box_melon,
    "MOTION" to R.drawable.ic_box_motion,
    "OCEAN" to R.drawable.ic_box_ocean,
    "PEACH" to R.drawable.ic_box_peach,
    "VANI" to R.drawable.ic_box_vani,
)

/** Icon box hàng theo mùi, dùng chung cho mọi màn (danh sách box, thẻ box vừa quét, ô sản phẩm, dòng hoàn, báo cáo). */
@Composable
fun ScentBoxIcon(productCode: String?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val image = scentBoxImage[productCode]
    if (image != null) {
        Image(painterResource(image), contentDescription = null, modifier = modifier.size(size).clearAndSetSemantics { }, contentScale = ContentScale.Fit)
    } else LineBoxIcon(productCode, modifier, size)
}

/** Icon kệ (thư mục Icon_New), dùng chung cho thẻ kệ/tầng, ô vị trí, vị trí nguồn, ô "Quản lý kệ" và bộ lọc. */
@Composable
fun ShelfIcon(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Image(painterResource(R.drawable.ic_shelf), contentDescription = null, modifier = modifier.size(size).clearAndSetSemantics { },
        contentScale = ContentScale.Fit)
}

/** Hình vẽ box cũ: chỉ dùng cho sản phẩm không có ảnh riêng. */
@Composable
private fun LineBoxIcon(productCode: String?, modifier: Modifier, size: Dp) {
    val stroke = SanovaColors.OnSurface
    val accent = scentAccent[productCode] ?: SanovaColors.Outline
    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        val w = this.size.width
        val h = this.size.height
        val s = Stroke(width = w * 0.042f)
        // Thùng 30/40 khung: mặt trước + nắp (tô màu nhạt của mùi) + mặt bên (xám nhạt)
        val front = Path().apply {
            moveTo(w * 0.125f, h * 0.333f); lineTo(w * 0.688f, h * 0.333f); lineTo(w * 0.688f, h * 0.875f); lineTo(w * 0.125f, h * 0.875f); close()
        }
        val top = Path().apply {
            moveTo(w * 0.125f, h * 0.333f); lineTo(w * 0.313f, h * 0.125f); lineTo(w * 0.875f, h * 0.125f); lineTo(w * 0.688f, h * 0.333f); close()
        }
        val side = Path().apply { moveTo(w * 0.688f, h * 0.333f); lineTo(w * 0.875f, h * 0.125f); lineTo(w * 0.875f, h * 0.667f); lineTo(w * 0.688f, h * 0.875f); close() }
        drawPath(front, Color.White)
        drawPath(top, accent.copy(alpha = 0.1f))
        drawPath(side, Color(0xFFEFF3F4))
        drawPath(front, stroke, style = s)
        drawPath(top, stroke, style = s)
        drawPath(side, stroke, style = s)
        val cx = w * 0.41f
        val cy = h * 0.62f
        val r = w * 0.14f
        val e = Stroke(width = w * 0.05f)
        when (productCode) {
            "LEMONGRASS" -> { drawLine(accent, Offset(cx - r, cy + r), Offset(cx + r * 0.6f, cy - r), w * 0.05f); drawLine(accent, Offset(cx - r * 0.4f, cy + r), Offset(cx + r, cy - r * 0.6f), w * 0.05f) }
            "PEACH" -> { drawCircle(accent, r * 0.85f, Offset(cx, cy + r * 0.1f)); drawLine(stroke, Offset(cx, cy - r * 0.75f), Offset(cx + r * 0.4f, cy - r * 1.1f), w * 0.035f) }
            "OCEAN" -> for (k in 0..1) {
                val y = cy - r * 0.4f + k * r * 0.8f
                val p = Path().apply { moveTo(cx - r, y); quadraticTo(cx - r * 0.5f, y - r * 0.5f, cx, y); quadraticTo(cx + r * 0.5f, y + r * 0.5f, cx + r, y) }
                drawPath(p, accent, style = e)
            }
            "LAVENDER" -> { drawLine(accent, Offset(cx, cy + r), Offset(cx, cy - r), w * 0.035f); for (k in 0..2) drawCircle(accent, r * 0.22f, Offset(cx + (if (k % 2 == 0) -1 else 1) * r * 0.3f, cy - r * 0.6f + k * r * 0.5f)) }
            "VANI" -> { for (k in 0..4) { val a = Math.toRadians(k * 72.0); drawCircle(accent, r * 0.32f, Offset(cx + (r * 0.55f * Math.cos(a)).toFloat(), cy + (r * 0.55f * Math.sin(a)).toFloat())) }; drawCircle(Color.White, r * 0.22f, Offset(cx, cy)) }
            "MELON" -> { drawCircle(accent, r, Offset(cx, cy), style = e); drawLine(accent, Offset(cx, cy - r), Offset(cx, cy + r), w * 0.035f); drawLine(accent, Offset(cx - r * 0.6f, cy - r * 0.7f), Offset(cx - r * 0.6f, cy + r * 0.7f), w * 0.03f); drawLine(accent, Offset(cx + r * 0.6f, cy - r * 0.7f), Offset(cx + r * 0.6f, cy + r * 0.7f), w * 0.03f) }
            "GENTLEMAN" -> { val p = Path().apply { moveTo(cx, cy); lineTo(cx - r, cy - r * 0.6f); lineTo(cx - r, cy + r * 0.6f); close(); moveTo(cx, cy); lineTo(cx + r, cy - r * 0.6f); lineTo(cx + r, cy + r * 0.6f); close() }; drawPath(p, accent) }
            "MOTION" -> for (k in 0..2) drawLine(accent, Offset(cx - r + k * r * 0.3f, cy - r * 0.6f + k * r * 0.6f), Offset(cx + r, cy - r * 0.6f + k * r * 0.6f), w * 0.04f)
            else -> drawRect(accent, Offset(cx - r * 0.5f, cy - r * 0.5f), Size(r, r))
        }
    }
}

/**
 * Thẻ box (M040, M051): [checkbox] icon thùng 40 → mã Bold 16 + mùi R14; PCS Bold 16 căn phải, ngày nhập lô/lên kệ R14 #637580;
 * vị trí R14 ở góc dưới trái. Checkbox chọn tách biệt với trạng thái đồng bộ.
 */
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
    onLongClick: (() -> Unit)? = null,
) {
    // Có checkbox: cả thẻ là một ô chọn (TalkBack đọc trạng thái chọn); không có: thẻ bấm để mở chi tiết.
    val toggle = selected != null && onToggle != null && enabled
    val cardModifier = if (toggle) modifier.clip(RoundedCornerShape(12.dp))
        .toggleable(value = selected == true, role = Role.Checkbox, onValueChange = { onToggle?.invoke() }) else modifier
    SanovaCard(cardModifier, onClick = if (!toggle && enabled) onClick else null, selected = selected == true,
        onLongClick = if (!toggle && enabled) onLongClick else null,
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = 10.dp, bottom = Spacing.lg)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    if (selected != null) {
                        SanovaCheckbox(selected, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(top = 6.dp).size(24.dp))
                        Spacer(Modifier.width(Spacing.lg))
                    }
                    ScentBoxIcon(productCode, Modifier.padding(top = 6.dp))
                    Spacer(Modifier.width(Spacing.md))
                    Column(Modifier.weight(1f)) {
                        Text(code, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        Text(productCode, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                    }
                }
                if (location != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(location, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                }
                if (note != null) {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(note, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(pcsText(pcs), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                if (receivedDate != null) {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(stringResource(R.string.box_received_on, Fmt.date(receivedDate)), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.Outline)
                }
                if (shelvedDate != null) {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(stringResource(R.string.box_shelved_on, Fmt.date(shelvedDate)), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.Outline)
                }
                trailing?.invoke()
            }
        }
    }
}

/** Nội dung cuộn của màn: lề 16, khoảng cách mặc định 12 (danh sách thẻ phiếu/box trong mockup dùng 8, thẻ điều hướng dùng 16). */
@Composable
fun PageColumn(padding: PaddingValues, spacing: Dp = Spacing.md, content: LazyListContent) {
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg, bottom = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

typealias LazyListContent = androidx.compose.foundation.lazy.LazyListScope.() -> Unit

/** Ô chức năng trang chủ (M002/M010): 104 dp, icon teal 24 ở góc trên trái, tiêu đề Bold 16. */
@Composable
fun TileButton(title: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, badge: String? = null,
    @DrawableRes image: Int? = null) {
    SanovaCard(modifier.heightIn(min = 104.dp), onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        if (image != null) {
            // Ảnh 28 dp + khoảng 6 dp = cùng chiều cao với icon 24 dp + 10 dp, để tiêu đề các ô vẫn thẳng hàng.
            Image(painterResource(image), contentDescription = null, modifier = Modifier.size(28.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.size(6.dp))
        } else {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.size(10.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
        if (badge != null) Text(badge, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun BoxIconPlaceholder() = Icon(SanovaIcons.Box, contentDescription = null)
