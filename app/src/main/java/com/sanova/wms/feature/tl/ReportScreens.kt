@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sanova.wms.feature.tl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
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
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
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

@Composable
private fun ReportLineCard(line: ReportLineDto, title: String, onClick: (() -> Unit)?) {
    SanovaCard(onClick = onClick) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        KeyValue(stringResource(R.string.report_opening), pcsOrMissing(line.openingPcs))
        if (line.cutoverOpeningPcs != 0) KeyValue(stringResource(R.string.report_cutover_opening), pcsText(line.cutoverOpeningPcs))
        KeyValue(stringResource(R.string.report_inbound), pcsText(line.inboundPcs))
        KeyValue(stringResource(R.string.report_return), pcsText(line.returnPcs))
        KeyValue(stringResource(R.string.report_issued), pcsText(line.issuedPcs))
        if (line.transferredPcs != 0) KeyValue(stringResource(R.string.report_transferred), pcsText(line.transferredPcs))
        KeyValue(stringResource(R.string.report_closing), pcsOrMissing(line.closingPcs), emphasis = true)
        KeyValue(stringResource(R.string.report_closing_boxes), line.closingBoxes?.let { boxText(it) } ?: stringResource(R.string.report_missing_value))
    }
}

@Composable
fun ReportScreen(nav: NavController, vm: ReportViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    var picker by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (vm.report == null) vm.load() }
    val c = vm.report
    val r = c?.value
    ScreenScaffold(stringResource(R.string.report_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.report_run), { vm.load() }, primaryEnabled = vm.from <= vm.to, loading = vm.loading,
            hint = if (vm.from > vm.to) stringResource(R.string.err_date_range) else null)
    }) { padding ->
        PageColumn(padding) {
            item { DateInput(stringResource(R.string.report_from), vm.from, { vm.from = it }, required = true, maxDate = vm.today) }
            item { DateInput(stringResource(R.string.report_to), vm.to, { vm.to = it }, required = true, maxDate = vm.today) }
            item {
                SelectorField(stringResource(R.string.field_product), vm.productId?.let { id -> products.firstOrNull { it.id == id }?.canonicalCode }
                    ?: stringResource(R.string.report_all_products), { picker = true })
            }
            if (vm.loading) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && r == null) item {
                EmptyState(Icons.Outlined.Assessment, stringResource(R.string.report_unavailable), errorText(c.error))
            }
            if (r != null) {
                item { CompletenessBanner(r) }
                item {
                    Text(stringResource(R.string.report_as_of, Fmt.dateTime(parseInstant(r.asOf)), r.cursor), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    ReportLineCard(r.totals, stringResource(R.string.report_totals, Fmt.date(r.from), Fmt.date(r.to))) {
                        nav.navigate(Routes.reportProduct(r.productId ?: ReportViewModel.ALL, r.from, r.to))
                    }
                }
                item { SectionTitle(stringResource(R.string.report_by_product)) }
                items(r.products.size) { i ->
                    val p = r.products[i]
                    ReportLineCard(p, p.productCode, p.productId?.let { id -> { nav.navigate(Routes.reportProduct(id, r.from, r.to)) } })
                }
                item {
                    Text(stringResource(R.string.report_sources_count, r.sourceReceiptCount), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (picker) SelectorSheet(stringResource(R.string.field_product),
        listOf(SelectorOption(ReportViewModel.ALL, stringResource(R.string.report_all_products))) + products.map { SelectorOption(it.id, it.canonicalCode, it.name) },
        vm.productId ?: ReportViewModel.ALL, { o -> vm.productId = o.id.takeIf { it != ReportViewModel.ALL }; picker = false }, { picker = false })
}

@Composable
fun ReceiptDtoCard(d: ReceiptDto, onClick: (() -> Unit)?) {
    SanovaCard(onClick = onClick) {
        Text("${d.serverDisplayNumber ?: d.localDisplayNumber} · ${receiptTypeLabel(d.type)}", style = MaterialTheme.typography.titleMedium)
        Text(listOf(Fmt.date(d.businessDate), d.creatorName, pcsText(d.totalPcs)).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        if (d.errors.isNotEmpty()) Text(d.errors.joinToString("\n") { "• " + it.message }, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun ReportProductScreen(nav: NavController, vm: ReportViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    LaunchedEffect(Unit) { vm.load(); vm.loadSources() }
    val r = vm.report?.value
    val name = vm.productId?.let { id -> products.firstOrNull { it.id == id }?.canonicalCode } ?: stringResource(R.string.report_all_products)
    ScreenScaffold(name, onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            item { Text(stringResource(R.string.report_range, Fmt.date(vm.from), Fmt.date(vm.to)), style = MaterialTheme.typography.bodyMedium) }
            if (vm.loading) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (r != null) {
                item { CompletenessBanner(r) }
                item { ReportLineCard(r.totals, name, null) }
            }
            val s = vm.sources
            if (s != null && s.fromCache) item { OfflineBanner(savedAt = s.savedAt) }
            item { SectionTitle(stringResource(R.string.report_sources)) }
            val list = s?.value
            if (s != null && list == null) item { Banner(BannerKind.WARNING, stringResource(R.string.report_unavailable), errorText(s.error)) }
            if (list != null && list.isEmpty()) item { Text(stringResource(R.string.report_no_sources), style = MaterialTheme.typography.bodyMedium) }
            if (list != null) items(list.size, key = { list[it].id }) { i -> ReceiptDtoCard(list[i]) { nav.navigate(Routes.timeline(list[i].id)) } }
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
private fun reconKindLabel(kind: String): String = stringResource(when (kind) {
    "BOX_BALANCE" -> R.string.recon_kind_box
    "RECEIPT_MOVEMENTS" -> R.string.recon_kind_receipt
    "LOCATION_OCCUPANCY" -> R.string.recon_kind_location
    else -> R.string.recon_kind_scope
})

@Composable
private fun reconResultLabel(result: String): String = stringResource(when (result) {
    "MATCHED" -> R.string.recon_result_matched
    "MISMATCH" -> R.string.recon_result_mismatch
    else -> R.string.recon_result_insufficient
})

@Composable
fun ReconScopeScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    val locations by vm.locations.collectAsState()
    val online by vm.isOnline.collectAsState()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.loadRuns() }
    ScreenScaffold(stringResource(R.string.recon_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.recon_run), { vm.create { id -> nav.navigate(Routes.reconResult(id)) } },
            primaryEnabled = online && vm.from <= vm.to, loading = vm.busy,
            secondaryText = stringResource(R.string.recon_server_pending), onSecondary = { nav.navigate(Routes.reconPending(vm.from.toString(), vm.to.toString())) },
            hint = if (!online) stringResource(R.string.recon_offline_hint) else null)
    }) { padding ->
        PageColumn(padding) {
            item { Banner(BannerKind.INFO, stringResource(R.string.recon_scope_note_title), stringResource(R.string.recon_scope_note)) }
            vm.error?.let { e -> item { Banner(BannerKind.ERROR, errorText(e.code), null) } }
            item { DateInput(stringResource(R.string.report_from), vm.from, { vm.from = it }, required = true, maxDate = vm.today) }
            item { DateInput(stringResource(R.string.report_to), vm.to, { vm.to = it }, required = true, maxDate = vm.today) }
            item {
                SelectorField(stringResource(R.string.field_location), vm.locationId?.let { id -> locations.firstOrNull { it.id == id }?.code }
                    ?: stringResource(R.string.recon_all_locations), { picker = "location" })
            }
            item {
                SelectorField(stringResource(R.string.field_product), vm.productId?.let { id -> products.firstOrNull { it.id == id }?.canonicalCode }
                    ?: stringResource(R.string.report_all_products), { picker = "product" })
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
                        null, { nav.navigate(Routes.reconResult(r.id)) })
                }
            }
        }
    }
    when (picker) {
        "location" -> SelectorSheet(stringResource(R.string.field_location),
            listOf(SelectorOption("", stringResource(R.string.recon_all_locations))) + locations.map { SelectorOption(it.id, it.code) },
            vm.locationId ?: "", { o -> vm.locationId = o.id.ifEmpty { null }; picker = null }, { picker = null }, searchable = true)
        "product" -> SelectorSheet(stringResource(R.string.field_product),
            listOf(SelectorOption("", stringResource(R.string.report_all_products))) + products.map { SelectorOption(it.id, it.canonicalCode, it.name) },
            vm.productId ?: "", { o -> vm.productId = o.id.ifEmpty { null }; picker = null }, { picker = null })
    }
}

@Composable
fun ReconResultScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.loadRun() }
    val c = vm.run
    val r = c?.value
    ScreenScaffold(stringResource(R.string.recon_result_title), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            if (vm.busy) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && r == null) item { EmptyState(Icons.Outlined.FactCheck, stringResource(R.string.recon_unavailable), errorText(c.error)) }
            if (r != null) {
                if (!r.scopeComplete) item { Banner(BannerKind.WARNING, stringResource(R.string.recon_scope_incomplete), stringResource(R.string.recon_scope_incomplete_message)) }
                item {
                    SanovaCard {
                        KeyValue(stringResource(R.string.report_range_label), "${Fmt.date(r.from)} – ${Fmt.date(r.to)}")
                        KeyValue(stringResource(R.string.recon_watermark), "#${r.watermark} · ${Fmt.dateTime(parseInstant(r.createdAt))}")
                        KeyValue(stringResource(R.string.recon_result_matched), "${r.matchedCount}")
                        KeyValue(stringResource(R.string.recon_result_mismatch), "${r.mismatchCount}", emphasis = r.mismatchCount > 0)
                        KeyValue(stringResource(R.string.recon_result_insufficient), "${r.insufficientCount}", emphasis = r.insufficientCount > 0)
                        KeyValue(stringResource(R.string.common_status), if (r.status == "SAVED") stringResource(R.string.recon_saved_by, r.savedByName ?: "—",
                            Fmt.dateTime(parseInstant(r.savedAt))) else stringResource(R.string.recon_not_saved))
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        listOf(ReconViewModel.FILTER_ATTENTION to R.string.recon_filter_attention, ReconViewModel.FILTER_MATCHED to R.string.recon_result_matched,
                            ReconViewModel.FILTER_ALL to R.string.filter_all).forEach { (key, label) ->
                            FilterChip(selected = vm.filter == key, onClick = { vm.filter = key }, label = { Text(stringResource(label)) })
                        }
                    }
                }
                val rows = vm.visibleItems(r)
                if (rows.isEmpty()) item { Text(stringResource(R.string.recon_nothing_here), style = MaterialTheme.typography.bodyMedium) }
                items(rows.size, key = { rows[it].id }) { i ->
                    val it0 = rows[i]
                    SanovaCard(onClick = { nav.navigate(Routes.reconItem(r.id, it0.id)) }) {
                        Text("${reconKindLabel(it0.kind)} · ${it0.boxCode ?: it0.receiptNumber ?: it0.locationCode ?: "—"}", style = MaterialTheme.typography.titleMedium)
                        Text(reconResultLabel(it0.result) + (it0.deltaPcs?.takeIf { d -> d != 0 }?.let { d -> " · Δ " + pcsText(d) } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (it0.result == "MATCHED") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                        Text(it0.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (it0.cause != null || it0.note != null) Text(listOfNotNull(it0.cause, it0.note).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun ReconItemScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    val online by vm.isOnline.collectAsState()
    LaunchedEffect(Unit) { vm.loadRun() }
    val r = vm.run?.value
    val item = r?.items?.firstOrNull { it.id == vm.itemId }
    ScreenScaffold(stringResource(R.string.recon_item_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (item != null) BottomActions(stringResource(R.string.common_save), { vm.saveItem { nav.popBackStack() } }, primaryEnabled = online, loading = vm.busy,
            hint = if (!online) stringResource(R.string.recon_offline_hint) else stringResource(R.string.recon_save_hint))
    }) { padding ->
        PageColumn(padding) {
            if (item == null) {
                if (vm.busy) item { LoadingBlock(stringResource(R.string.common_loading)) }
                return@PageColumn
            }
            vm.error?.let { e ->
                item {
                    Banner(BannerKind.ERROR, errorText(e.code), when (e.code) {
                        "SNAPSHOT_CHANGED" -> stringResource(R.string.recon_snapshot_changed_hint)
                        "VERSION_CONFLICT" -> stringResource(R.string.version_conflict_hint)
                        else -> null
                    }, actionText = stringResource(R.string.common_reload), onAction = { vm.error = null; vm.loadRun() })
                }
            }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.recon_kind), reconKindLabel(item.kind))
                    KeyValue(stringResource(R.string.recon_result), reconResultLabel(item.result), emphasis = item.result != "MATCHED")
                    item.boxCode?.let { KeyValue(stringResource(R.string.lookup_box), it) }
                    item.locationCode?.let { KeyValue(stringResource(R.string.field_location), it) }
                    item.receiptNumber?.let { KeyValue(stringResource(R.string.receipt_field_number), it) }
                    KeyValue(stringResource(R.string.recon_reference), pcsOrMissing(item.referencePcs))
                    KeyValue(stringResource(R.string.recon_computed), pcsOrMissing(item.computedPcs))
                    item.deltaPcs?.let { KeyValue(stringResource(R.string.recon_delta), pcsText(it), emphasis = it != 0) }
                    Text(item.detail, style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                TextInput(stringResource(R.string.recon_cause), vm.cause, { vm.cause = it.take(64) }, supporting = stringResource(R.string.recon_cause_hint))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(R.string.recon_cause_unsynced, R.string.recon_cause_wrong_location, R.string.recon_cause_count, R.string.recon_cause_data_entry).forEach { id ->
                        val t = stringResource(id)
                        AssistChip(onClick = { vm.cause = t }, label = { Text(t) })
                    }
                }
            }
            item { TextInput(stringResource(R.string.recon_note), vm.note, { vm.note = it.take(1000) }, singleLine = false, minLines = 3) }
            item {
                SectionTitle(stringResource(R.string.recon_resolution))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf("NEEDS_ACTION" to R.string.recon_resolution_needs_action, "RESOLVED" to R.string.recon_resolution_resolved).forEach { (key, label) ->
                        FilterChip(selected = vm.resolution == key, onClick = { vm.resolution = key }, label = { Text(stringResource(label)) })
                    }
                }
                Text(stringResource(R.string.recon_no_stock_change), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun ReconPendingScreen(nav: NavController, vm: ReconViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.loadPending() }
    val c = vm.pending
    val list = c?.value
    ScreenScaffold(stringResource(R.string.recon_server_pending), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            item { Text(stringResource(R.string.report_range, Fmt.date(vm.from), Fmt.date(vm.to)), style = MaterialTheme.typography.bodyMedium) }
            item { Banner(BannerKind.INFO, stringResource(R.string.recon_pending_note_title), stringResource(R.string.recon_pending_note)) }
            if (c == null) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && list == null) item { Banner(BannerKind.ERROR, stringResource(R.string.recon_unavailable), errorText(c.error)) }
            if (list != null && list.isEmpty()) item { Text(stringResource(R.string.recon_pending_none), style = MaterialTheme.typography.bodyMedium) }
            if (list != null) items(list.size, key = { list[it].id }) { i -> ReceiptDtoCard(list[i]) { nav.navigate(Routes.timeline(list[i].id)) } }
        }
    }
}
