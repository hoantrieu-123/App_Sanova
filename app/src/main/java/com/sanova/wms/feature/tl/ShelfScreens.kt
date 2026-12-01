@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.tl

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.sanova.wms.R
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.CreateLocationRequest
import com.sanova.wms.core.data.net.LocationLabelDto
import com.sanova.wms.core.data.net.ProblemBody
import com.sanova.wms.core.data.net.UpdateLocationRequest
import com.sanova.wms.core.data.repo.Cached
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.OnlineRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.ui.components.FILTER_ALL
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BottomBarSurface
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.FilterField
import com.sanova.wms.ui.components.FilterIconButton
import com.sanova.wms.ui.components.FilterSheet
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NoResults
import com.sanova.wms.ui.components.NumberInput
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.Pill
import com.sanova.wms.ui.components.PrimaryButton
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ShelfIcon
import com.sanova.wms.ui.components.SanovaCheckbox
import com.sanova.wms.ui.components.SanovaChip
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SearchField
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Lỗi thao tác máy chủ: mã ổn định + trường liên quan (nếu có). */
data class FormError(val code: String, val fields: Set<String> = emptySet())

fun problemFields(p: ProblemBody?): Set<String> {
    val d = p?.details as? JsonObject ?: return emptySet()
    val single = (d["field"] as? JsonPrimitive)?.content
    val many = (d["fields"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
    return (many + listOfNotNull(single)).toSet()
}

fun <T> ApiResult<T>.toFormError(): FormError? = when (this) {
    is ApiResult.Ok -> null
    is ApiResult.Http -> FormError(problem?.code?.ifEmpty { null } ?: "HTTP_$status", problemFields(problem))
    is ApiResult.NotSent -> FormError("OFFLINE")
    is ApiResult.MaybeSent -> FormError(reason)
}

private val shelfCodePattern = Regex("^[A-Z0-9][A-Z0-9-]{0,31}$")
private val tierCodePattern = Regex("^[A-Z0-9]{1,16}$")

/**
 * Quản lý kệ/tầng (TL): chỉ ghi khi có mạng; máy chủ kiểm tra quyền, trùng mã, sức chứa < số chỗ đang dùng, phiên bản.
 */
@HiltViewModel
class ShelfViewModel @Inject constructor(
    savedState: SavedStateHandle,
    catalog: CatalogRepository,
    private val online: OnlineRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val wid = active?.warehouse?.warehouseId ?: ""
    val warehouseCode = active?.warehouse?.code ?: ""
    val isOnline = connectivity.online
    val shelves = catalog.shelves(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val projection = catalog.projection(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val shelfId: String? = savedState["shelfId"]
    val locationId: String? = savedState["locationId"]

    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<FormError?>(null)
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var activeFlag by mutableStateOf(true)
    var tierCode by mutableStateOf("")
    var tierName by mutableStateOf("")
    var capacity by mutableStateOf("")
    val allowed = mutableStateListOf<String>()
    private var version = 0
    var occupied by mutableStateOf(0)
        private set
    var label by mutableStateOf<Cached<LocationLabelDto>?>(null)
        private set
    var loadingLabel by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            if (locationId != null) {
                val l = locations.first { list -> list.any { it.id == locationId } }.first { it.id == locationId }
                tierCode = l.tierCode; tierName = l.tierName; capacity = l.capacitySlots.toString(); activeFlag = l.active; version = l.version
                occupied = l.occupiedSlots
                allowed.addAll(l.allowedProductIds.split(',').filter { it.isNotBlank() })
            } else if (shelfId != null) {
                val s = shelves.first { list -> list.any { it.id == shelfId } }.first { it.id == shelfId }
                code = s.code; name = s.name; activeFlag = s.active; version = s.version
                val tiers = locations.value.filter { it.shelfId == shelfId }.map { it.tierCode }
                // Gợi ý mã tầng kế tiếp khi mã hiện có đều là số.
                if (tiers.isNotEmpty() && tiers.all { t -> t.all { it.isDigit() } }) tierCode = ((tiers.maxOf { it.toInt() }) + 1).toString()
                else if (tiers.isEmpty()) tierCode = "1"
            }
        }
    }

    fun saveShelf(onDone: (String) -> Unit) = viewModelScope.launch {
        error = null
        val c = code.trim().uppercase()
        val n = name.trim()
        val bad = buildSet {
            if (shelfId == null && !shelfCodePattern.matches(c)) add("code")
            if (n.isEmpty() || n.length > 64) add("name")
        }
        if (bad.isNotEmpty()) { error = FormError("VALIDATION_FAILED", bad); return@launch }
        saving = true
        val r = if (shelfId == null) online.createShelf(wid, c, n) else online.updateShelf(wid, shelfId, n, activeFlag, version)
        saving = false
        when (r) {
            is ApiResult.Ok -> onDone(r.value.id)
            else -> error = r.toFormError()
        }
    }

    /** Xóa kệ đang xem: chỉ khi online; lỗi (còn hàng, đã có lịch sử, bị sửa đồng thời) hiện ở banner lỗi của màn. */
    fun deleteShelf(onDone: () -> Unit) = viewModelScope.launch {
        val sid = shelfId ?: return@launch
        val current = shelves.value.firstOrNull { it.id == sid } ?: return@launch
        error = null
        saving = true
        val r = online.deleteShelf(wid, sid, current.version)
        saving = false
        when (r) {
            is ApiResult.Ok -> onDone()
            else -> error = r.toFormError()
        }
    }

    fun saveTier(onDone: () -> Unit) = viewModelScope.launch {
        error = null
        val sid = shelfId ?: return@launch
        val tc = tierCode.trim().uppercase()
        val tn = tierName.trim()
        val cap = capacity.toIntOrNull()
        val bad = buildSet {
            if (locationId == null && !tierCodePattern.matches(tc)) add("tierCode")
            if (tn.isEmpty() || tn.length > 64) add("tierName")
            if (cap == null || cap < 0 || cap > 10_000) add("capacitySlots")
        }
        if (bad.isNotEmpty() || cap == null) { error = FormError("VALIDATION_FAILED", bad); return@launch }
        if (locationId != null && cap < occupied) { error = FormError("CAPACITY_BELOW_OCCUPANCY", setOf("capacitySlots")); return@launch }
        saving = true
        val r = if (locationId == null) online.createLocation(wid, sid, CreateLocationRequest(tc, tn, cap, allowed.toList()))
        else online.updateLocation(wid, locationId, UpdateLocationRequest(tn, cap, activeFlag, allowed.toList(), version))
        saving = false
        when (r) {
            is ApiResult.Ok -> onDone()
            else -> error = r.toFormError()
        }
    }

    fun loadLabel() = viewModelScope.launch {
        val id = locationId ?: return@launch
        loadingLabel = true
        label = online.label(id)
        loadingLabel = false
    }
}

/**
 * M020 (danh sách kệ) / M025 (ngoại tuyến): mốc dữ liệu, tìm kệ/tầng + bộ lọc, chip "Đang sử dụng" / "Ngừng sử dụng",
 * thẻ kệ (icon kệ, tên, số tầng · sức chứa, đã dùng, badge "Đầy"); nút "+ Thêm kệ".
 */
@Composable
fun ShelvesScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val online by vm.isOnline.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var activeTab by rememberSaveable { mutableStateOf(true) }
    // Bộ lọc Trạng thái = "Tất cả": hiện cả kệ đang dùng lẫn ngừng sử dụng.
    var allStatuses by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    val q = query.trim().uppercase()
    val shown = shelves.filter { s ->
        (allStatuses || s.active == activeTab) && (q.isEmpty() || s.code.uppercase().contains(q) || s.name.uppercase().contains(q) ||
            locations.any { it.shelfId == s.id && (it.code.uppercase().contains(q) || it.tierName.uppercase().contains(q)) })
    }
    ScreenScaffold(stringResource(R.string.shelves_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomBarSurface {
            PrimaryButton(stringResource(R.string.shelf_add), { nav.navigate(Routes.shelfForm()) }, Modifier.fillMaxWidth(), enabled = online,
                icon = SanovaIcons.Plus)
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            if (!online) item { Banner(BannerKind.OFFLINE, stringResource(R.string.shelf_offline_title), stringResource(R.string.shelf_offline_message)) }
            item { DataStamp(cursor?.lastSuccessAt) }
            if (online) {
                item {
                    Row(Modifier.padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        SearchField(query, { query = it.take(32) }, stringResource(R.string.shelf_search), Modifier.weight(1f))
                        Spacer(Modifier.width(Spacing.md))
                        FilterIconButton(if (activeTab && !allStatuses) 0 else 1, { showFilter = true })
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        SanovaChip(stringResource(R.string.common_active), activeTab && !allStatuses, { activeTab = true; allStatuses = false })
                        SanovaChip(stringResource(R.string.common_inactive), !activeTab && !allStatuses, { activeTab = false; allStatuses = false })
                    }
                }
            }
            if (shown.isEmpty()) item { NoResults(stringResource(R.string.shelves_empty), null) }
            items(shown.size, key = { shown[it].id }) { i ->
                val s = shown[i]
                val locs = locations.filter { it.shelfId == s.id }
                val cap = locs.sumOf { it.capacitySlots }
                val occ = locs.sumOf { projection?.occupancy?.get(it.id) ?: it.occupiedSlots }
                ShelfCard(s.name, stringResource(R.string.shelf_card_summary, locs.size, cap), if (online) stringResource(R.string.shelf_used, occ) else null,
                    full = cap > 0 && occ >= cap) { nav.navigate(Routes.shelf(s.id)) }
            }
        }
    }
    if (showFilter) FilterSheet(
        title = stringResource(R.string.filter_title),
        fields = listOf(FilterField("status", SanovaIcons.Box, stringResource(R.string.common_status), listOf(
            SelectorOption("active", stringResource(R.string.common_active)), SelectorOption("inactive", stringResource(R.string.common_inactive))))),
        values = mapOf("status" to when { allStatuses -> FILTER_ALL; activeTab -> null; else -> "inactive" }),
        onApply = { v ->
            allStatuses = v["status"] == FILTER_ALL
            activeTab = v["status"] != "inactive"
            showFilter = false
        },
        onDismiss = { showFilter = false },
    )
}

/** Thẻ kệ/tầng (M020/M021): icon kệ #173542, tiêu đề Bold 16, các dòng R14 #5D707A, badge "Đầy", mũi tên phải. */
@Composable
private fun ShelfCard(title: String, line1: String, line2: String?, full: Boolean = false, onClick: () -> Unit) {
    SanovaCard(onClick = onClick, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.md, top = Spacing.lg, bottom = Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShelfIcon(Modifier.align(Alignment.Top), size = 32.dp)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Text(line1, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                line2?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant) }
                if (full) {
                    Spacer(Modifier.height(Spacing.sm))
                    Pill(stringResource(R.string.shelf_full))
                }
            }
            Icon(SanovaIcons.ChevronRight, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
        }
    }
}

/** M021: thẻ Kho / Trạng thái / Tổng sức chứa / Đã dùng (chạm để sửa kệ); "Danh sách tầng"; nút "Nhãn QR" + "Thêm tầng". */
@Composable
fun ShelfDetailScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val online by vm.isOnline.collectAsState()
    var pickLabel by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val s = shelves.firstOrNull { it.id == vm.shelfId }
    val locs = locations.filter { it.shelfId == s?.id }
    ScreenScaffold(s?.name ?: stringResource(R.string.field_shelf), onBack = { nav.popBackStack() }, actions = {
        // Xóa kệ (TL, cần mạng): máy chủ chỉ cho xóa kệ không còn hàng và chưa có lịch sử phiếu.
        if (s != null) TopBarIcon(SanovaIcons.Trash, stringResource(R.string.shelf_delete), onClick = { confirmDelete = true }, enabled = online && !vm.saving)
    }, bottomBar = {
        if (s != null) BottomActions(stringResource(R.string.tier_add), { nav.navigate(Routes.tierForm(s.id)) }, primaryEnabled = online && s.active,
            secondaryText = stringResource(R.string.label_qr), onSecondary = { if (locs.size == 1) nav.navigate(Routes.label(locs.first().id)) else pickLabel = true })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (s == null) {
                item { NoResults(stringResource(R.string.data_none), null) }
                return@PageColumn
            }
            val cap = locs.sumOf { it.capacitySlots }
            val occ = locs.sumOf { projection?.occupancy?.get(it.id) ?: it.occupiedSlots }
            vm.error?.let { e -> item { ErrorBanner(e) } }
            item {
                SanovaCard(onClick = if (online) ({ nav.navigate(Routes.shelfForm(s.id)) }) else null, contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = 10.dp)) {
                    KeyValue(stringResource(R.string.field_warehouse), vm.warehouseCode)
                    KeyValue(stringResource(R.string.common_status), stringResource(if (s.active) R.string.common_active else R.string.common_inactive))
                    KeyValue(stringResource(R.string.shelf_capacity_total), stringResource(R.string.slots_value, cap))
                    KeyValue(stringResource(R.string.shelf_used_label), stringResource(R.string.slots_value, occ))
                }
            }
            item { SectionTitle(stringResource(R.string.shelf_tiers_title)) }
            items(locs.size, key = { locs[it].id }) { i ->
                val l = locs[i]
                val lo = projection?.occupancy?.get(l.id) ?: l.occupiedSlots
                ShelfCard(l.tierName, stringResource(R.string.tier_slots, lo, l.capacitySlots) + (if (!l.active) " · " + stringResource(R.string.common_inactive) else ""),
                    null) { nav.navigate(Routes.tierForm(s.id, l.id)) }
            }
        }
    }
    if (pickLabel) SelectorSheet(stringResource(R.string.label_pick_tier), locs.map { SelectorOption(it.id, it.tierName, it.code) }, null,
        { o -> pickLabel = false; nav.navigate(Routes.label(o.id)) }, { pickLabel = false }, searchable = false)
    if (confirmDelete && s != null) ConfirmDialog(
        title = stringResource(R.string.shelf_delete_title, s.code),
        message = stringResource(R.string.shelf_delete_message),
        confirmText = stringResource(R.string.shelf_delete_confirm),
        onConfirm = { confirmDelete = false; vm.deleteShelf { nav.popBackStack() } },
        onDismiss = { confirmDelete = false },
        destructive = true,
    )
}

@Composable
private fun ErrorBanner(e: FormError?) {
    if (e != null) Banner(BannerKind.ERROR, errorText(e.code), if (e.code == "VERSION_CONFLICT") stringResource(R.string.version_conflict_hint) else null)
}

/** Ô "Trạng thái" dạng chọn (M022/M023): Đang sử dụng / Ngừng sử dụng. */
@Composable
private fun StatusField(active: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    SelectorField(stringResource(R.string.common_status), stringResource(if (active) R.string.common_active else R.string.common_inactive), { open = true },
        modifier, required = true, enabled = enabled)
    if (open) SelectorSheet(stringResource(R.string.common_status), listOf(
        SelectorOption("1", stringResource(R.string.common_active)), SelectorOption("0", stringResource(R.string.common_inactive))),
        if (active) "1" else "0", { o -> onChange(o.id == "1"); open = false }, { open = false }, searchable = false)
}

/** M022 "Thêm kệ": Kho (chỉ đọc), Mã kệ, Tên kệ, Trạng thái; nút "Hủy" + "Tạo kệ" (sửa: "Lưu thay đổi"). */
@Composable
fun ShelfFormScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val online by vm.isOnline.collectAsState()
    val editing = vm.shelfId != null
    val e = vm.error
    ScreenScaffold(stringResource(if (editing) R.string.shelf_edit else R.string.shelf_add), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(if (editing) R.string.common_save_changes else R.string.shelf_create),
            { vm.saveShelf { id -> nav.popBackStack(); if (!editing) nav.navigate(Routes.shelf(id)) } },
            primaryEnabled = online, loading = vm.saving, secondaryText = stringResource(R.string.common_cancel), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            e?.let { item { ErrorBanner(it) } }
            item { TextInput(stringResource(R.string.field_warehouse), vm.warehouseCode, {}, readOnly = true) }
            item {
                TextInput(stringResource(R.string.shelf_code), vm.code, { vm.code = it.uppercase().take(32) }, required = true, readOnly = editing,
                    error = if (e != null && "code" in e.fields) errorText(e.code) else null)
            }
            item {
                TextInput(stringResource(R.string.shelf_name), vm.name, { vm.name = it.take(64) }, required = true,
                    error = if (e != null && "name" in e.fields) stringResource(R.string.err_name_required) else null)
            }
            item { StatusField(vm.activeFlag, enabled = editing, onChange = { vm.activeFlag = it }, modifier = Modifier.width(180.dp)) }
        }
    }
}

/** M023: Kho, Mã kệ | Tên kệ (chỉ đọc), Tầng | Mã vị trí, Tên tầng, Sức chứa (chỗ box), Trạng thái; sản phẩm được phép; "Hủy" + "Lưu thay đổi". */
@Composable
fun TierFormScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val online by vm.isOnline.collectAsState()
    val products by vm.products.collectAsState()
    val shelves by vm.shelves.collectAsState()
    val editing = vm.locationId != null
    val e = vm.error
    val shelf = shelves.firstOrNull { it.id == vm.shelfId }
    ScreenScaffold(stringResource(if (editing) R.string.tier_edit else R.string.tier_add), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(if (editing) R.string.common_save_changes else R.string.tier_add), { vm.saveTier { nav.popBackStack() } },
            primaryEnabled = online, loading = vm.saving, secondaryText = stringResource(R.string.common_cancel), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            e?.let { item { ErrorBanner(it) } }
            item { TextInput(stringResource(R.string.field_warehouse), vm.warehouseCode, {}, readOnly = true) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    TextInput(stringResource(R.string.shelf_code), shelf?.code ?: "", {}, Modifier.weight(1f), readOnly = true)
                    TextInput(stringResource(R.string.shelf_name), shelf?.name ?: "", {}, Modifier.weight(1f), required = true, readOnly = true)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    TextInput(stringResource(R.string.tier_code), vm.tierCode, { vm.tierCode = it.uppercase().take(16) }, Modifier.weight(1f), readOnly = editing,
                        error = if (e != null && "tierCode" in e.fields) errorText(e.code) else null)
                    TextInput(stringResource(R.string.tier_location_code), if (shelf != null && vm.tierCode.isNotBlank()) "${shelf.code}-L${vm.tierCode.uppercase()}" else "", {},
                        Modifier.weight(1f), readOnly = true)
                }
            }
            item {
                TextInput(stringResource(R.string.tier_name), vm.tierName, { vm.tierName = it.take(64) }, required = true,
                    error = if (e != null && "tierName" in e.fields) stringResource(R.string.err_name_required) else null)
            }
            item {
                NumberInput(stringResource(R.string.tier_capacity), vm.capacity, { vm.capacity = it }, required = true,
                    supporting = if (editing) stringResource(R.string.tier_capacity_hint_edit, vm.occupied) else null,
                    error = if (e != null && "capacitySlots" in e.fields) errorText(if (e.code == "CAPACITY_BELOW_OCCUPANCY") e.code else "INVALID_QUANTITY") else null)
            }
            item { StatusField(vm.activeFlag, enabled = editing, onChange = { vm.activeFlag = it }) }
            item { SectionTitle(stringResource(R.string.tier_allowed_products)) }
            items(products.size, key = { products[it].id }) { i ->
                val p = products[i]
                val checked = p.id in vm.allowed
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = {
                    if (it) vm.allowed.add(p.id) else vm.allowed.remove(p.id)
                }), verticalAlignment = Alignment.CenterVertically) {
                    SanovaCheckbox(checked, onCheckedChange = null, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(Spacing.md))
                    Text(p.canonicalCode, style = MaterialTheme.typography.bodyLarge, color = SanovaColors.OnSurface)
                }
            }
        }
    }
}

/** Nhãn vị trí: QR tạo cục bộ bằng ZXing từ payload máy chủ cấp; chia sẻ PNG qua FileProvider (in qua ứng dụng đích). */
object LabelRenderer {
    fun render(label: LocationLabelDto, size: Int = 640): Bitmap {
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8")
        val matrix = QRCodeWriter().encode(label.qrPayload, BarcodeFormat.QR_CODE, size, size, hints)
        val textArea = 180
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        val bmp = Bitmap.createBitmap(size, size + textArea, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        val canvas = Canvas(bmp)
        val bg = Paint().apply { color = Color.WHITE }
        canvas.drawRect(0f, size.toFloat(), size.toFloat(), (size + textArea).toFloat(), bg)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textAlign = Paint.Align.CENTER; textSize = 76f; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText(label.code, size / 2f, size + 86f, paint)
        paint.textSize = 38f
        paint.typeface = Typeface.DEFAULT
        canvas.drawText("${label.warehouseCode} · ${label.shelfCode} · ${label.tierName}", size / 2f, size + 146f, paint)
        return bmp
    }

    /** Chỉ mã QR (hiển thị trên màn M024, ô màu #173542 như mockup); ảnh để in vẫn dùng [render]. */
    fun renderQr(label: LocationLabelDto, size: Int = 480): Bitmap {
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8")
        val matrix = QRCodeWriter().encode(label.qrPayload, BarcodeFormat.QR_CODE, size, size, hints)
        val dark = 0xFF173542.toInt()
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) dark else Color.WHITE }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { setPixels(pixels, 0, size, 0, 0, size, size) }
    }

    fun share(context: Context, bmp: Bitmap, code: String, chooserTitle: String) {
        val dir = File(context.cacheDir, "labels").apply { mkdirs() }
        val file = File(dir, "label-" + code.replace(Regex("[^A-Za-z0-9-]"), "_") + ".png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }
}

/** M024: thẻ Vị trí / Mã vị trí / Kho, khung mã QR, mã chữ, ghi chú; nút "In hoặc lưu nhãn". */
@Composable
fun LabelScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.loadLabel() }
    val c = vm.label
    val label = c?.value
    val bitmap = remember(label) { label?.let { LabelRenderer.render(it) } }
    val qr = remember(label) { label?.let { LabelRenderer.renderQr(it) } }
    val chooser = stringResource(R.string.label_share)
    ScreenScaffold(stringResource(R.string.label_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (bitmap != null && label != null) BottomBarSurface {
            PrimaryButton(stringResource(R.string.label_share), { LabelRenderer.share(context, bitmap, label.code, chooser) }, Modifier.fillMaxWidth(),
                icon = SanovaIcons.Save)
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (vm.loadingLabel) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && label == null) item { Banner(BannerKind.ERROR, stringResource(R.string.label_unavailable), errorText(c.error)) }
            if (qr != null && label != null) {
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.field_location), "${label.shelfCode} / ${label.tierName}")
                        KeyValue(stringResource(R.string.tier_location_code), label.code)
                        KeyValue(stringResource(R.string.field_warehouse), label.warehouseCode)
                    }
                }
                item {
                    SanovaCard(contentPadding = PaddingValues(Spacing.xl)) {
                        Image(qr.asImageBitmap(), contentDescription = stringResource(R.string.label_qr_cd, label.code),
                            modifier = Modifier.size(180.dp).align(Alignment.CenterHorizontally))
                    }
                }
                item {
                    Text(label.code, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                    Spacer(Modifier.height(Spacing.lg))
                    Text(stringResource(R.string.label_note), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                }
            }
        }
    }
}
