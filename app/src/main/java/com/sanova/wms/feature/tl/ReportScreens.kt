@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sanova.wms.feature.tl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.ReceiptDto
import com.sanova.wms.core.data.net.ReconciliationItemDto
import com.sanova.wms.core.data.net.ReconciliationNote
import com.sanova.wms.core.data.net.ReconciliationRequest
import com.sanova.wms.core.data.net.ReconciliationRunDto
import com.sanova.wms.core.data.net.ReportLineDto
import com.sanova.wms.core.data.net.ShelfStockReportDto
import com.sanova.wms.core.data.repo.Cached
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.OnlineRepository
import com.sanova.wms.core.data.repo.parseInstant
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BusinessCalendar
import com.sanova.wms.feature.receipt.receiptTypeIcon
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BottomBarSurface
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.NoResults
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.Pill
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScentBoxIcon
import com.sanova.wms.ui.components.SanovaChip
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SecondaryButton
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ================================================================ báo cáo tồn kệ (UC TL)

/**
 * Báo cáo theo khoảng ngày nghiệp vụ. Số liệu do máy chủ tính từ sổ chuyển động; khi thiếu tồn đầu
 * (trước ngày bắt đầu sổ) giá trị là null và hiển thị "Chưa đủ dữ liệu" — không đổi thành 0.
 */
@HiltViewModel
class ReportViewModel @Inject constructor(
    savedState: SavedStateHandle,
    catalog: CatalogRepository,
    private val online: OnlineRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val wid = active?.warehouse?.warehouseId ?: ""
    val today: LocalDate = BusinessCalendar.today(active?.warehouse?.timeZone)
    val warehouseCode = active?.warehouse?.code ?: ""
    val isOnline = connectivity.online
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    var from by mutableStateOf(savedState.get<String>("from")?.let(LocalDate::parse) ?: today.withDayOfMonth(1))
    var to by mutableStateOf(savedState.get<String>("to")?.let(LocalDate::parse) ?: today)
    var productId by mutableStateOf(savedState.get<String>("productId")?.takeIf { it != ALL })
    var report by mutableStateOf<Cached<ShelfStockReportDto>?>(null)
        private set
    var sources by mutableStateOf<Cached<List<ReceiptDto>>?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    fun load() = viewModelScope.launch {
        if (from > to) return@launch
        loading = true
        report = online.report(wid, from.toString(), to.toString(), productId)
        loading = false
    }

    fun loadSources() = viewModelScope.launch { sources = online.reportSources(wid, from.toString(), to.toString(), productId) }

    companion object { const val ALL = "ALL" }
}

@Composable
private fun pcsOrMissing(v: Int?): String = v?.let { pcsText(it) } ?: stringResource(R.string.report_missing_value)

@Composable
private fun CompletenessBanner(r: ShelfStockReportDto) {
    when (r.completeness) {
        "COMPLETE" -> {}
        "OPENING_UNKNOWN" -> Banner(BannerKind.WARNING, stringResource(R.string.report_opening_unknown),
            stringResource(R.string.report_opening_unknown_message, Fmt.date(r.ledgerStartDate)) + (r.missingReason?.let { "\n$it" } ?: ""))
        else -> Banner(BannerKind.ERROR, stringResource(R.string.report_insufficient),
            stringResource(R.string.report_insufficient_message) + (r.missingReason?.let { "\n$it" } ?: ""))
    }
}

/** Thẻ các thành phần tồn (M048/M049): Tồn đầu kỳ, Nhập đã đồng bộ, Xuất cho bộ phận, Hoàn về kệ [, Điều chuyển cùng kho]. */
@Composable
private fun ReportMovementsCard(line: ReportLineDto, showTransfer: Boolean) {
    InfoCard {
        KeyValue(stringResource(R.string.report_opening), pcsOrMissing(line.openingPcs))
        KeyValue(stringResource(R.string.report_inbound), pcsText(line.inboundPcs))
        KeyValue(stringResource(R.string.report_issued), pcsText(line.issuedPcs))
        KeyValue(stringResource(R.string.report_return), pcsText(line.returnPcs))
        if (showTransfer) KeyValue(stringResource(R.string.report_transferred), stringResource(R.string.report_transfer_no_change))
    }
}

/** M048: mốc dữ liệu, Từ ngày | Đến ngày, Phạm vi (chỉ đọc), "Tổng hợp tồn", thành phần tồn, dòng từng sản phẩm; M050: chưa có dữ liệu. */
@Composable
fun ReportScreen(nav: NavController, vm: ReportViewModel = hiltViewModel()) {
    LaunchedEffect(vm.from, vm.to) { if (vm.from <= vm.to) vm.load() }
    val c = vm.report
    val r = c?.value
    ScreenScaffold(stringResource(R.string.report_title), onBack = { nav.popBackStack() }, actions = {
        TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { vm.load() }, iconSize = 28.dp)
    }, bottomBar = {
        if (r != null && r.products.isNotEmpty()) BottomBarSurface {
            SecondaryButton(stringResource(R.string.report_view_product_detail), {
                nav.navigate(Routes.reportProduct(r.products.firstOrNull()?.productId ?: ReportViewModel.ALL, r.from, r.to))
            }, Modifier.fillMaxWidth())
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item { DataStamp(r?.asOf?.let { parseInstant(it) }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    DateInput(stringResource(R.string.filter_from), vm.from, { vm.from = it }, Modifier.weight(1f), required = true, maxDate = vm.today,
                        error = if (vm.from > vm.to) stringResource(R.string.err_date_range) else null)
                    DateInput(stringResource(R.string.filter_to), vm.to, { vm.to = it }, Modifier.weight(1f), required = true, maxDate = vm.today)
                }
            }
            item { TextInput(stringResource(R.string.report_scope), stringResource(R.string.report_scope_value, vm.warehouseCode), {}, readOnly = true) }
            if (vm.loading) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && r == null) item { NoResults(stringResource(R.string.report_unavailable), errorText(c.error)) }
            if (r != null) {
                item { CompletenessBanner(r) }
                if (r.products.isEmpty()) item { NoResults(stringResource(R.string.report_empty_title), stringResource(R.string.history_empty_hint)) }
                else {
                    item {
                        SanovaCard {
                            Text(stringResource(R.string.report_summary_title), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                            Spacer(Modifier.height(Spacing.xs))
                            KeyValue(stringResource(R.string.report_closing_synced), pcsOrMissing(r.totals.closingPcs))
                        }
                    }
                    item { ReportMovementsCard(r.totals, showTransfer = true) }
                    items(r.products.size) { i ->
                        val p = r.products[i]
                        SanovaCard(onClick = p.productId?.let { id -> { nav.navigate(Routes.reportProduct(id, r.from, r.to)) } },
                            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.md, top = Spacing.md, bottom = Spacing.md)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ScentBoxIcon(p.productCode, size = 32.dp)
                                Spacer(Modifier.width(Spacing.md))
                                Column(Modifier.weight(1f)) {
                                    Text(p.productCode, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                                    Text(stringResource(R.string.report_on_shelf_value, pcsOrMissing(p.closingPcs)), style = MaterialTheme.typography.bodyMedium,
                                        color = SanovaColors.OnSurfaceVariant)
                                }
                                Icon(SanovaIcons.ChevronRight, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Thẻ phiếu nguồn (M049, M121): icon nghiệp vụ, số phiếu, "Nhập kho · 192 PCS", "NV01 · 13/11 · 09:25", badge trạng thái. */
@Composable
fun ReceiptDtoCard(d: ReceiptDto, badge: String, onClick: (() -> Unit)?) {
    SanovaCard(Modifier.heightIn(min = 112.dp), onClick = onClick, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = 10.dp, bottom = Spacing.md)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(receiptTypeIcon(d.type), contentDescription = null, tint = SanovaColors.Primary, modifier = Modifier.padding(top = 6.dp).size(24.dp))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(d.serverDisplayNumber ?: d.localDisplayNumber, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(2.dp))
                Text("${receiptTypeLabel(d.type)} · ${pcsText(d.totalPcs)}", style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                Text("${d.creatorCode} · ${Fmt.shortDateTime(parseInstant(d.committedAt ?: d.serverReceivedAt))}", style = MaterialTheme.typography.bodySmall,
                    color = SanovaColors.OnSurfaceVariant)
                if (d.errors.isNotEmpty()) Text(d.errors.joinToString("\n") { it.message }, style = MaterialTheme.typography.bodySmall, color = SanovaColors.Error)
            }
            Spacer(Modifier.width(Spacing.sm))
            Box(Modifier.padding(top = 2.dp)) { Pill(badge) }
        }
    }
}

/** M049 "Tồn LAVENDER": thẻ sản phẩm (kỳ báo cáo, mốc cập nhật, tồn trên kệ), thành phần tồn, "Phiếu nguồn". */
@Composable
fun ReportProductScreen(nav: NavController, vm: ReportViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    LaunchedEffect(Unit) { vm.load(); vm.loadSources() }
    val r = vm.report?.value
    val name = vm.productId?.let { id -> products.firstOrNull { it.id == id }?.canonicalCode } ?: stringResource(R.string.report_all_products)
    ScreenScaffold(stringResource(R.string.report_product_title, name), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (vm.loading) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (r != null) {
                item { CompletenessBanner(r) }
                item {
                    SanovaCard {
                        Text(name, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        Spacer(Modifier.height(Spacing.xs))
                        KeyValue(stringResource(R.string.report_period), "${Fmt.date(vm.from)} – ${Fmt.date(vm.to)}")
                        KeyValue(stringResource(R.string.report_as_of_label), Fmt.dateTime(parseInstant(r.asOf)))
                        KeyValue(stringResource(R.string.product_on_shelf), pcsOrMissing(r.totals.closingPcs))
                    }
                }
                item { ReportMovementsCard(r.totals, showTransfer = false) }
            }
            val s = vm.sources
            if (s != null && s.fromCache) item { OfflineBanner(savedAt = s.savedAt) }
            item { SectionTitle(stringResource(R.string.report_sources)) }
            val list = s?.value
            if (s != null && list == null) item { Banner(BannerKind.WARNING, stringResource(R.string.report_unavailable), errorText(s.error)) }
            if (list != null && list.isEmpty()) item { Text(stringResource(R.string.report_no_sources), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant) }
            if (list != null) items(list.size, key = { list[it].id }) { i ->
                ReceiptDtoCard(list[i], stringResource(R.string.status_synced)) { nav.navigate(Routes.timeline(list[i].id)) }
            }
        }
    }
}

// ================================================================ đối soát

/**
 * Đối soát CHỈ ĐỌC dữ liệu máy chủ tại một mốc (watermark); lưu ghi chú/nguyên nhân không sửa tồn.
 * Không thấy được phiếu còn nằm trên máy khác chưa gửi — ghi rõ trên màn hình.
 */
@HiltViewModel
class ReconViewModel @Inject constructor(
    savedState: SavedStateHandle,
    catalog: CatalogRepository,
    private val online: OnlineRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val wid = active?.warehouse?.warehouseId ?: ""
    val today: LocalDate = BusinessCalendar.today(active?.warehouse?.timeZone)
    val isOnline = connectivity.online
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val warehouseCode = active?.warehouse?.code ?: ""
    /** "TL01 · Mark" (M032 "Người thực hiện"). */
    val userLabel = active?.account?.let { "${it.employeeCode} · ${it.displayName}" } ?: ""
    val runId: String? = savedState["runId"]
    val itemId: String? = savedState["itemId"]
    var from by mutableStateOf(savedState.get<String>("from")?.let(LocalDate::parse) ?: today)
    var to by mutableStateOf(savedState.get<String>("to")?.let(LocalDate::parse) ?: today)
    var locationId by mutableStateOf<String?>(null)
    var productId by mutableStateOf<String?>(null)
    var runs by mutableStateOf<Cached<List<ReconciliationRunDto>>?>(null)
        private set
    var run by mutableStateOf<Cached<ReconciliationRunDto>?>(null)
        private set
    var pending by mutableStateOf<Cached<List<ReceiptDto>>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<FormError?>(null)
    var filter by mutableStateOf(FILTER_ATTENTION)
    var cause by mutableStateOf("")
    var note by mutableStateOf("")
    var resolution by mutableStateOf<String?>(null)
    private var editLoaded = false

    fun loadRuns() = viewModelScope.launch { runs = online.recons(wid) }

    fun loadRun() = viewModelScope.launch {
        val id = runId ?: return@launch
        busy = true
        run = online.recon(id)
        busy = false
        val item = run?.value?.items?.firstOrNull { it.id == itemId }
        if (item != null && !editLoaded) {
            cause = item.cause ?: ""; note = item.note ?: ""; resolution = item.resolution; editLoaded = true
        }
    }

    fun create(onCreated: (String) -> Unit) = viewModelScope.launch {
        if (from > to) return@launch
        error = null
        busy = true
        val r = online.createRecon(wid, ReconciliationRequest(from.toString(), to.toString(), locationId, productId))
        busy = false
        when (r) {
            is ApiResult.Ok -> onCreated(r.value.id)
            else -> error = r.toFormError()
        }
    }

    fun saveItem(onSaved: () -> Unit) = viewModelScope.launch {
        val current = run?.value ?: return@launch
        val id = itemId ?: return@launch
        error = null
        busy = true
        val r = online.saveRecon(current.id, current.version, listOf(ReconciliationNote(id, cause.trim().ifEmpty { null }, note.trim().ifEmpty { null }, resolution)))
        busy = false
        when (r) {
            is ApiResult.Ok -> { run = Cached(r.value, System.currentTimeMillis(), false, null); onSaved() }
            else -> error = r.toFormError()
        }
    }

    fun loadPending() = viewModelScope.launch { pending = online.serverPending(wid, from.toString(), to.toString()) }

    fun visibleItems(r: ReconciliationRunDto): List<ReconciliationItemDto> = when (filter) {
        FILTER_ATTENTION -> r.items.filter { it.result != "MATCHED" }
        FILTER_MATCHED -> r.items.filter { it.result == "MATCHED" }
        else -> r.items
    }

    companion object {
        const val FILTER_ATTENTION = "ATTENTION"
        const val FILTER_MATCHED = "MATCHED"
        const val FILTER_ALL = "ALL"
    }
}

@Composable
private fun reconResultLabel(result: String): String = stringResource(when (result) {
    "MATCHED" -> R.string.recon_result_matched
    "MISMATCH" -> R.string.status_needs_action
    else -> R.string.recon_result_insufficient
})

/** Tiêu đề dòng đối soát (M031): "LA021 · T001 / Tầng 2". */
private fun ReconciliationItemDto.title(locations: List<LocationEntity>): String {
    val loc = locationCode?.let { code -> locations.firstOrNull { it.code == code }?.let { "${it.shelfCode} / ${it.tierName}" } ?: code }
    return listOfNotNull(boxCode ?: receiptNumber, loc).joinToString(" · ").ifEmpty { "—" }
}

/** M030: mốc dữ liệu, Kho (chỉ đọc), Từ ngày | Đến ngày, Sản phẩm, Kệ | Tầng; nút "Tải dữ liệu đối soát". */
@Composable
fun ReconScopeScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    val locations by vm.locations.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val online by vm.isOnline.collectAsState()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var shelf by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.loadRuns() }
    val selectedLoc = locations.firstOrNull { it.id == vm.locationId }
    val shelfCode = shelf ?: selectedLoc?.shelfCode
    ScreenScaffold(stringResource(R.string.recon_title), onBack = { nav.popBackStack() }, actions = {
        TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { nav.navigate(Routes.LOADING_DATA) }, iconSize = 28.dp)
    }, bottomBar = {
        BottomActions(stringResource(R.string.recon_run), { vm.create { id -> nav.navigate(Routes.reconResult(id)) } },
            primaryEnabled = online && vm.from <= vm.to, loading = vm.busy)
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item { DataStamp(cursor?.lastSuccessAt) }
            vm.error?.let { e -> item { Banner(BannerKind.ERROR, errorText(e.code), null) } }
            item { TextInput(stringResource(R.string.field_warehouse), vm.warehouseCode, {}, readOnly = true) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    DateInput(stringResource(R.string.filter_from), vm.from, { vm.from = it }, Modifier.weight(1f), required = true, maxDate = vm.today,
                        error = if (vm.from > vm.to) stringResource(R.string.err_date_range) else null)
                    DateInput(stringResource(R.string.filter_to), vm.to, { vm.to = it }, Modifier.weight(1f), required = true, maxDate = vm.today)
                }
            }
            item {
                SelectorField(stringResource(R.string.field_product), vm.productId?.let { id -> products.firstOrNull { it.id == id }?.canonicalCode }
                    ?: stringResource(R.string.filter_all), { picker = "product" })
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    SelectorField(stringResource(R.string.field_shelf), shelfCode ?: stringResource(R.string.filter_all), { picker = "shelf" }, Modifier.weight(1f))
                    SelectorField(stringResource(R.string.field_tier), selectedLoc?.tierName ?: stringResource(R.string.filter_all), { picker = "tier" }, Modifier.weight(1f),
                        enabled = shelfCode != null)
                }
            }
            val runs = vm.runs
            if (runs != null && runs.fromCache) item { OfflineBanner(savedAt = runs.savedAt) }
            val list = runs?.value ?: emptyList()
            if (list.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.recon_history)) }
                items(list.size, key = { list[it].id }) { i ->
                    val r = list[i]
                    NavRow("${Fmt.date(r.from)} – ${Fmt.date(r.to)}",
                        stringResource(R.string.recon_run_summary, r.matchedCount, r.mismatchCount, r.insufficientCount) + " · " + r.createdByName,
                        SanovaIcons.Reconcile, { nav.navigate(Routes.reconResult(r.id)) })
                }
            }
        }
    }
    when (picker) {
        "product" -> SelectorSheet(stringResource(R.string.field_product),
            listOf(SelectorOption("", stringResource(R.string.filter_all))) + products.map { SelectorOption(it.id, it.canonicalCode, it.name) },
            vm.productId ?: "", { o -> vm.productId = o.id.ifEmpty { null }; picker = null }, { picker = null })
        "shelf" -> SelectorSheet(stringResource(R.string.field_shelf),
            listOf(SelectorOption("", stringResource(R.string.filter_all))) + locations.map { it.shelfCode }.distinct().sorted().map { SelectorOption(it, it) },
            shelfCode ?: "", { o -> shelf = o.id.ifEmpty { null }; if (selectedLoc?.shelfCode != o.id) vm.locationId = null; picker = null }, { picker = null }, searchable = true)
        "tier" -> SelectorSheet(stringResource(R.string.field_tier),
            listOf(SelectorOption("", stringResource(R.string.filter_all))) + locations.filter { it.shelfCode == shelfCode }.map { SelectorOption(it.id, it.tierName, it.code) },
            vm.locationId ?: "", { o -> vm.locationId = o.id.ifEmpty { null }; picker = null }, { picker = null })
    }
}

/**
 * M031: thẻ Phạm vi / Mốc dữ liệu, chip "Tất cả" / "Chênh lệch" / "Phiếu chờ", thẻ kết quả (icon, tiêu đề, mô tả, badge);
 * M034: không có dữ liệu trong phạm vi ("Quay lại" + "Đổi phạm vi").
 */
@Composable
fun ReconResultScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    val locations by vm.locations.collectAsState()
    LaunchedEffect(Unit) { vm.loadRun() }
    val c = vm.run
    val r = c?.value
    val empty = r != null && r.items.isEmpty()
    ScreenScaffold(stringResource(R.string.recon_result_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (empty) BottomActions(stringResource(R.string.recon_change_scope), { nav.popBackStack() },
            secondaryText = stringResource(R.string.common_back), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            if (vm.busy) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && r == null) item { NoResults(stringResource(R.string.recon_unavailable), errorText(c.error)) }
            if (r != null) {
                if (empty) {
                    item { DataStamp(parseInstant(r.createdAt)) }
                    item { NoResults(stringResource(R.string.recon_empty_title), stringResource(R.string.history_empty_hint)) }
                    return@PageColumn
                }
                if (!r.scopeComplete) item { Banner(BannerKind.WARNING, stringResource(R.string.recon_scope_incomplete), stringResource(R.string.recon_scope_incomplete_message)) }
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.recon_scope_label), "${vm.warehouseCode} · ${Fmt.date(r.from).take(5)}–${Fmt.date(r.to)}")
                        KeyValue(stringResource(R.string.recon_watermark), Fmt.dateTime(parseInstant(r.createdAt)))
                    }
                }
                item {
                    Row(Modifier.padding(top = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        SanovaChip(stringResource(R.string.filter_all), vm.filter == ReconViewModel.FILTER_ALL, { vm.filter = ReconViewModel.FILTER_ALL })
                        SanovaChip(stringResource(R.string.recon_filter_attention), vm.filter == ReconViewModel.FILTER_ATTENTION, { vm.filter = ReconViewModel.FILTER_ATTENTION })
                        SanovaChip(stringResource(R.string.recon_pending_chip), false, { nav.navigate(Routes.reconPending(r.from, r.to)) })
                    }
                }
                val rows = vm.visibleItems(r)
                if (rows.isEmpty()) item { Text(stringResource(R.string.recon_nothing_here), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant) }
                items(rows.size, key = { rows[it].id }) { i ->
                    val it0 = rows[i]
                    SanovaCard(onClick = { nav.navigate(Routes.reconItem(r.id, it0.id)) }, contentPadding = PaddingValues(Spacing.lg)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(when (it0.result) { "MATCHED" -> SanovaIcons.CheckCircle; "MISMATCH" -> SanovaIcons.Reconcile; else -> SanovaIcons.Warning },
                                contentDescription = null, tint = SanovaColors.Primary, modifier = Modifier.size(24.dp).align(Alignment.Top))
                            Spacer(Modifier.width(Spacing.md))
                            Column(Modifier.weight(1f)) {
                                Text(it0.title(locations), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                                Text(it0.detail, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                                Spacer(Modifier.height(Spacing.sm))
                                Pill(reconResultLabel(it0.result))
                            }
                            Icon(SanovaIcons.ChevronRight, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
                        }
                    }
                }
                item { Text(stringResource(R.string.recon_result_note), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant,
                    modifier = Modifier.padding(top = Spacing.sm)) }
            }
        }
    }
}

/**
 * M033 "Chi tiết chênh lệch": thẻ Box / Vị trí / Mốc đối soát / Phiếu liên quan, banner "Chưa khớp dữ liệu", Nguyên nhân (chọn),
 * Ghi chú / Hướng xử lý; "Phiếu nguồn" + "Lưu ghi chú". Lưu xong → M032 "Đã lưu ghi chú". Dữ liệu đổi → M035.
 */
@Composable
fun ReconItemScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    val online by vm.isOnline.collectAsState()
    val locations by vm.locations.collectAsState()
    var saved by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickCause by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.loadRun() }
    val r = vm.run?.value
    val item = r?.items?.firstOrNull { it.id == vm.itemId }
    val e = vm.error
    val changed = e?.code == "SNAPSHOT_CHANGED"
    val title = stringResource(when { saved != null -> R.string.recon_saved_title; changed -> R.string.recon_changed_title; else -> R.string.recon_item_title })
    ScreenScaffold(title, onBack = { nav.popBackStack() }, bottomBar = {
        when {
            saved != null -> BottomActions(stringResource(R.string.recon_back_to_result), { nav.popBackStack() })
            changed -> BottomActions(stringResource(R.string.recon_reload_related), { vm.error = null; vm.loadRun() },
                secondaryText = stringResource(R.string.recon_review_again), onSecondary = { vm.error = null })
            item != null -> BottomActions(stringResource(R.string.recon_save_note), { vm.saveItem { saved = System.currentTimeMillis() } }, primaryEnabled = online, loading = vm.busy,
                secondaryText = stringResource(R.string.recon_source_receipt), onSecondary = { item.receiptId?.let { nav.navigate(Routes.timeline(it)) } })
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (item == null) {
                if (vm.busy) item { LoadingBlock(stringResource(R.string.common_loading)) }
                return@PageColumn
            }
            if (saved != null) {
                item { Banner(BannerKind.SUCCESS, stringResource(R.string.recon_saved_banner_title), stringResource(R.string.recon_saved_banner_message)) }
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.filter_creator), vm.userLabel)
                        KeyValue(stringResource(R.string.recon_saved_at), Fmt.dateTime(saved))
                    }
                }
                return@PageColumn
            }
            if (changed) {
                item { Banner(BannerKind.INFO, stringResource(R.string.recon_changed_banner_title), stringResource(R.string.recon_changed_banner_message)) }
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.recon_watermark_viewing), Fmt.dateTime(parseInstant(r.createdAt)))
                        KeyValue(stringResource(R.string.recon_new_data), item.receiptNumber ?: "—")
                    }
                }
                return@PageColumn
            }
            e?.let { err -> item { Banner(BannerKind.ERROR, errorText(err.code), if (err.code == "VERSION_CONFLICT") stringResource(R.string.version_conflict_hint) else null) } }
            item {
                InfoCard {
                    item.boxCode?.let { KeyValue(stringResource(R.string.lookup_box), it) }
                    item.locationCode?.let { code -> KeyValue(stringResource(R.string.field_location), locations.firstOrNull { it.code == code }?.let { "${it.shelfCode} / ${it.tierName}" } ?: code) }
                    KeyValue(stringResource(R.string.recon_watermark_short), Fmt.dateTime(parseInstant(r.createdAt)))
                    item.receiptNumber?.let { KeyValue(stringResource(R.string.recon_related_receipt), it) }
                }
            }
            if (item.result != "MATCHED") item {
                Banner(BannerKind.INFO, stringResource(R.string.recon_mismatch_banner),
                    item.detail + (item.deltaPcs?.takeIf { d -> d != 0 }?.let { d -> " · Δ " + pcsText(d) } ?: ""), icon = SanovaIcons.Reconcile)
            }
            item {
                SelectorField(stringResource(R.string.recon_cause), vm.cause.ifBlank { stringResource(R.string.recon_cause_unknown) }, { pickCause = true }, required = true)
            }
            item { TextInput(stringResource(R.string.recon_note), vm.note, { vm.note = it.take(1000) }, singleLine = false, minLines = 2) }
        }
    }
    if (pickCause) {
        val causes = listOf(R.string.recon_cause_unknown, R.string.recon_cause_unsynced, R.string.recon_cause_wrong_location, R.string.recon_cause_count,
            R.string.recon_cause_data_entry).map { stringResource(it) }
        SelectorSheet(stringResource(R.string.recon_cause), causes.map { SelectorOption(it, it) }, vm.cause.ifBlank { causes.first() },
            { o -> vm.cause = if (o.id == causes.first()) "" else o.id; pickCause = false }, { pickCause = false }, searchable = false)
    }
}

/** M121 "Phiếu chờ trong phạm vi": dòng phạm vi R12, thẻ phiếu "Chờ đồng bộ"; nút "Về kết quả". */
@Composable
fun ReconPendingScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.loadPending() }
    val c = vm.pending
    val list = c?.value
    ScreenScaffold(stringResource(R.string.recon_server_pending), onBack = { nav.popBackStack() }, bottomBar = {
        BottomBarSurface { SecondaryButton(stringResource(R.string.recon_back_to_result), { nav.popBackStack() }, Modifier.fillMaxWidth()) }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            item {
                Text(stringResource(R.string.recon_pending_scope, vm.warehouseCode, "${Fmt.date(vm.from).take(5)}–${Fmt.date(vm.to)}"),
                    style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
            }
            if (c == null) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && list == null) item { Banner(BannerKind.ERROR, stringResource(R.string.recon_unavailable), errorText(c.error)) }
            if (list != null && list.isEmpty()) item { NoResults(stringResource(R.string.recon_pending_none), null) }
            if (list != null) items(list.size, key = { list[it].id }) { i ->
                ReceiptDtoCard(list[i], stringResource(R.string.status_pending)) { nav.navigate(Routes.timeline(list[i].id)) }
            }
        }
    }
}
