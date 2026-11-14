@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sanova.wms.feature.move

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.CompleteResult
import com.sanova.wms.core.data.repo.Issue
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BusinessCalendar
import com.sanova.wms.core.domain.Limits
import com.sanova.wms.core.domain.ProjectedBox
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.feature.inbound.issueText
import com.sanova.wms.feature.scan.ScanHit
import com.sanova.wms.feature.scan.ScanPurpose
import com.sanova.wms.feature.scan.ScanResultEffect
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.StepIndicator
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.UnsavedChangesDialog
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * UC xuất kho (M051–M059) và điều chuyển (M070–M081): chọn box THỰC đang trên kệ theo projection
 * (cache đã xác nhận + phiếu chờ trên máy). Tổng PCS luôn là SUM PCS thực tế của box đã chọn.
 */
@HiltViewModel
class MoveViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: ReceiptRepository,
    catalog: CatalogRepository,
    session: SessionManager,
) : ViewModel() {
    val localId: String = savedState["localId"] ?: ""
    private val active = session.active
    private val wid = active?.warehouse?.warehouseId ?: ""
    val creator = "${active?.account?.employeeCode ?: ""} · ${active?.account?.displayName ?: ""}"
    val today: LocalDate = BusinessCalendar.today(active?.warehouse?.timeZone)
    val receipt = repo.receipt(localId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val lines = repo.lines(localId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val departments = catalog.departments(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val projection = catalog.projection(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val selected = mutableStateListOf<String>()
    var sourceLocationId by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var filterProduct by mutableStateOf<String?>(null)
    var filterLocation by mutableStateOf<String?>(null)
    /** Số mã quét bị bỏ qua lần gần nhất (không trên kệ / khác vị trí nguồn / thuộc phiếu chờ khác). */
    var skippedScan by mutableStateOf(0)
    var issues by mutableStateOf<List<Issue>>(emptyList())
        private set
    var reason by mutableStateOf("")
        private set
    private var loaded = false
    private var persistJob: Job? = null

    init {
        viewModelScope.launch {
            val r = receipt.first { it != null }!!
            reason = r.reason
            val existing = repo.linesNow(localId)
            selected.addAll(existing.mapNotNull { it.boxId })
            sourceLocationId = existing.firstOrNull()?.sourceLocationId
            loaded = true
        }
    }

    fun isTransfer() = receipt.value?.type == ReceiptType.TRANSFER.wire

    /** Box có thể chọn: đang trên kệ theo projection, không thuộc phiếu chờ khác, khớp bộ lọc. */
    fun candidates(): List<ProjectedBox> {
        val p = projection.value ?: return emptyList()
        val q = query.trim().uppercase()
        val locs = locations.value.associateBy { it.id }
        val transfer = isTransfer()
        return p.boxes.values.filter { pb ->
            pb.onShelf && pb.box.id !in p.lockedBy &&
                (!transfer || pb.box.locationId == sourceLocationId) &&
                (filterProduct == null || pb.box.productId == filterProduct) &&
                (filterLocation == null || pb.box.locationId == filterLocation) &&
                (q.isEmpty() || pb.box.boxCode.contains(q) || pb.box.productCode.contains(q) ||
                    (locs[pb.box.locationId]?.code?.contains(q) == true))
        }.sortedWith(compareBy({ locs[it.box.locationId]?.code }, { it.box.boxCode }))
    }

    fun selectedBoxes(): List<ProjectedBox> = selected.mapNotNull { projection.value?.boxes?.get(it) }

    fun toggle(id: String) { if (id in selected) selected.remove(id) else selected.add(id) }

    fun chooseSource(id: String) {
        if (sourceLocationId != id) selected.clear()
        sourceLocationId = id
    }

    fun onScan(hits: List<ScanHit>) {
        val p = projection.value ?: return
        var skipped = 0
        for (h in hits) {
            val pb = p.byCode(h.code)
            if (pb == null || !pb.onShelf || pb.box.id in p.lockedBy) { skipped++; continue }
            if (isTransfer()) {
                if (sourceLocationId == null) sourceLocationId = pb.box.locationId
                if (pb.box.locationId != sourceLocationId) { skipped++; continue }
            }
            if (pb.box.id !in selected) selected.add(pb.box.id)
        }
        skippedScan = skipped
    }

    fun persistSelection(then: () -> Unit) = viewModelScope.launch {
        val locs = locations.value.associateBy { it.id }
        val dest = repo.linesNow(localId).firstOrNull()?.destLocationId?.let { locs[it] }?.takeIf { it.id != sourceLocationId }
        repo.setBoxes(localId, selectedBoxes(), locs, dest)
        then()
    }

    fun setDestination(loc: LocationEntity) = viewModelScope.launch { repo.setDestination(localId, loc) }
    fun setDepartment(id: String) = viewModelScope.launch { repo.updateDraft(localId) { it.copy(departmentId = id) } }
    fun setDate(d: LocalDate) = viewModelScope.launch { repo.updateDraft(localId) { it.copy(businessDate = d.toString()) } }

    fun onReason(v: String) {
        reason = v.take(Limits.MAX_REASON)
        if (!loaded) return
        persistJob?.cancel()
        persistJob = viewModelScope.launch { delay(400); repo.updateDraft(localId) { it.copy(reason = reason) } }
    }

    /** Ghi ngay thay đổi đang chờ rồi mới điều hướng — không để ViewModel bị hủy giữa chừng làm mất dữ liệu. */
    fun flush(then: () -> Unit) = viewModelScope.launch {
        persistJob?.cancel()
        if (loaded) repo.updateDraft(localId) { it.copy(reason = reason) }
        then()
    }

    fun complete(onSaved: () -> Unit) = viewModelScope.launch {
        persistJob?.cancel()
        if (loaded) repo.updateDraft(localId) { it.copy(reason = reason) }
        val proj = projection.value ?: return@launch
        when (val r = repo.complete(localId, proj, locations.value.associateBy { it.id })) {
            is CompleteResult.Saved -> onSaved()
            is CompleteResult.Invalid -> issues = r.issues
        }
    }

    fun isEmptyDraft() = selected.isEmpty() && lines.value.isEmpty() && reason.isBlank()
    fun discard(onDone: () -> Unit) = viewModelScope.launch { repo.deleteDraft(localId); onDone() }
}

private val transferSteps = listOf(R.string.step_source, R.string.step_destination, R.string.step_review)

@Composable
fun BoxSelectScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    val products by vm.products.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    ScanResultEffect(nav) { vm.onScan(it) }
    val isTransfer = r?.type == ReceiptType.TRANSFER.wire
    val back: () -> Unit = { if (vm.isEmptyDraft()) vm.discard { nav.popBackStack() } else leaving = true }
    BackHandler(onBack = back)
    val chosen = vm.selectedBoxes()
    val locs = locations.associateBy { it.id }
    val list = vm.candidates()
    val filterCount = listOf(vm.filterProduct, vm.filterLocation).count { it != null }
    ScreenScaffold(stringResource(if (isTransfer) R.string.transfer_select_title else R.string.issue_select_title), onBack = back, actions = {
        IconButton(onClick = { picker = "filter" }) {
            BadgedBox(badge = { if (filterCount > 0) Badge { Text("$filterCount") } }) {
                Icon(Icons.Filled.FilterAlt, stringResource(R.string.cd_open_filter))
            }
        }
    }, bottomBar = {
        BottomActions(
            primaryText = stringResource(if (isTransfer) R.string.transfer_choose_destination else R.string.common_continue),
            onPrimary = { vm.persistSelection { nav.navigate(if (isTransfer) Routes.destination(vm.localId) else Routes.issueForm(vm.localId)) } },
            primaryEnabled = chosen.isNotEmpty(),
            secondaryText = if (chosen.isNotEmpty()) stringResource(R.string.common_clear_selection) else null,
            onSecondary = { vm.selected.clear() },
            hint = if (chosen.isEmpty()) stringResource(R.string.select_boxes_hint) else null,
        )
    }) { padding ->
        PageColumn(padding) {
            if (isTransfer) item { StepIndicator(transferSteps.map { stringResource(it) }, 0) }
            item { DataStamp(cursor?.lastSuccessAt) }
            if (projection != null && projection?.boxes.isNullOrEmpty()) item {
                EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.data_none), stringResource(R.string.lookup_no_cache_hint))
            }
            if (vm.skippedScan > 0) item {
                Banner(BannerKind.WARNING, pluralStringResource(R.plurals.scan_skipped, vm.skippedScan, vm.skippedScan),
                    stringResource(if (isTransfer) R.string.scan_skipped_transfer_hint else R.string.scan_skipped_hint),
                    actionText = stringResource(R.string.common_ok), onAction = { vm.skippedScan = 0 })
            }
            if (isTransfer) item {
                SelectorField(stringResource(R.string.field_source_location), vm.sourceLocationId?.let { locs[it]?.code }, { picker = "source" }, required = true,
                    supporting = stringResource(R.string.transfer_source_hint))
            }
            item {
                TextInput(stringResource(R.string.lookup_search_hint), vm.query, { vm.query = it.take(32) }, trailing = {
                    IconButton(onClick = { nav.navigate(Routes.scan(ScanPurpose.EXISTING_BOX.name, multi = true)) }) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = stringResource(R.string.cd_scan_box))
                    }
                })
            }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.select_count), boxText(chosen.size))
                    KeyValue(stringResource(R.string.select_total), pcsText(chosen.sumOf { it.box.onShelfPcs }), emphasis = true)
                }
            }
            if (!isTransfer || vm.sourceLocationId != null) {
                item { SectionTitle(stringResource(R.string.select_list_title, list.size)) }
                items(list.size, key = { list[it].box.id }) { i ->
                    val pb = list[i]
                    BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs, locs[pb.box.locationId]?.code, receivedDate = pb.box.receivedDate,
                        shelvedDate = pb.box.shelvedDate,
                        note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) },
                        selected = pb.box.id in vm.selected, onToggle = { vm.toggle(pb.box.id) })
                }
            }
        }
    }
    when (picker) {
        "source" -> SelectorSheet(stringResource(R.string.field_source_location), locations.filter { it.active }.map { l ->
            val onLoc = projection?.boxes?.values?.filter { it.onShelf && it.box.locationId == l.id && it.box.id !in (projection?.lockedBy ?: emptyMap()) }
                ?: emptyList()
            SelectorOption(l.id, l.code, "${boxText(onLoc.size)} · ${pcsText(onLoc.sumOf { it.box.onShelfPcs })}", enabled = onLoc.isNotEmpty(),
                reason = if (onLoc.isEmpty()) stringResource(R.string.location_empty) else null)
        }, vm.sourceLocationId, { o -> vm.chooseSource(o.id); picker = null }, { picker = null }, searchable = true)
        "filter" -> SelectorSheet(stringResource(R.string.filter_title), listOf(SelectorOption("", stringResource(R.string.filter_clear))) +
            products.map { SelectorOption("p:${it.id}", it.canonicalCode, stringResource(R.string.filter_product)) } +
            locations.map { SelectorOption("l:${it.id}", it.code, stringResource(R.string.field_location)) },
            null, { o ->
                when {
                    o.id.isEmpty() -> { vm.filterProduct = null; vm.filterLocation = null }
                    o.id.startsWith("p:") -> vm.filterProduct = o.id.removePrefix("p:")
                    else -> vm.filterLocation = o.id.removePrefix("l:")
                }
                picker = null
            }, { picker = null }, searchable = true)
    }
    if (leaving) UnsavedChangesDialog(onKeepEditing = { leaving = false },
        onSaveDraft = { leaving = false; vm.persistSelection { vm.flush { nav.popBackStack() } } },
        onDiscard = { leaving = false; vm.discard { nav.popBackStack() } })
}

@Composable
private fun ReasonField(label: String, vm: MoveViewModel, submitted: Boolean, suggestions: List<Int>) {
    TextInput(label, vm.reason, { vm.onReason(it) }, required = true, singleLine = false,
        error = if (submitted && vm.reason.isBlank()) stringResource(R.string.err_reason_required) else null)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        suggestions.forEach { id ->
            val t = stringResource(id)
            AssistChip(onClick = { vm.onReason(t) }, label = { Text(t) })
        }
    }
}

@Composable
fun IssueFormScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    var picker by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val back: () -> Unit = { vm.flush { nav.popBackStack() } }
    BackHandler(onBack = back)
    val receipt = r ?: return
    ScreenScaffold(stringResource(R.string.uc_issue), onBack = back, bottomBar = {
        BottomActions(stringResource(R.string.common_review), {
            submitted = true
            if (receipt.departmentId != null && vm.reason.isNotBlank()) vm.flush { nav.navigate(Routes.moveReview(vm.localId)) }
        }, secondaryText = stringResource(R.string.common_save_draft), onSecondary = { vm.flush { nav.popBackStack(Routes.HOME, false) } })
    }) { padding ->
        PageColumn(padding) {
            item {
                Text(stringResource(R.string.receipt_creator_readonly, vm.creator), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                SelectorField(stringResource(R.string.field_department_receive), departments.firstOrNull { it.id == receipt.departmentId }?.name,
                    { picker = true }, required = true,
                    error = if (submitted && receipt.departmentId == null) stringResource(R.string.err_department_required) else null,
                    supporting = stringResource(R.string.issue_department_hint))
            }
            item { DateInput(stringResource(R.string.field_issue_date), LocalDate.parse(receipt.businessDate), { vm.setDate(it) }, required = true, maxDate = vm.today) }
            item { ReasonField(stringResource(R.string.field_reason_issue), vm, submitted, listOf(R.string.reason_issue_packing, R.string.reason_issue_loose)) }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.issue_sources), lines.mapNotNull { it.sourceLocationCode }.distinct().joinToString(", ").ifEmpty { "—" })
                    KeyValue(stringResource(R.string.select_count), "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}", emphasis = true)
                }
            }
            items(lines.size, key = { lines[it].lineId }) { i ->
                val l = lines[i]
                BoxRow(l.boxCode, l.productCode, l.actualPcs, l.sourceLocationCode, receivedDate = l.receivedDate)
            }
        }
    }
    if (picker) SelectorSheet(stringResource(R.string.field_department_receive), departments.map { SelectorOption(it.id, it.name, it.code) },
        receipt.departmentId, { o -> vm.setDepartment(o.id); picker = false }, { picker = false })
}

@Composable
fun DestinationScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val lines by vm.lines.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    var submitted by rememberSaveable { mutableStateOf(false) }
    ScanResultEffect(nav) { hits ->
        hits.firstOrNull()?.locationId?.let { id -> vm.locations.value.firstOrNull { it.id == id && it.id != vm.sourceLocationId }?.let { vm.setDestination(it) } }
    }
    val back: () -> Unit = { vm.flush { nav.popBackStack() } }
    BackHandler(onBack = back)
    val source = lines.firstOrNull()?.sourceLocationId
    val productIds = lines.map { it.productId }.toSet()
    val need = lines.size
    val dest = lines.firstOrNull()?.destLocationId
    val destCode = locations.firstOrNull { it.id == dest }?.code
    ScreenScaffold(stringResource(R.string.transfer_destination_title), onBack = back, bottomBar = {
        BottomActions(
            if (destCode != null) stringResource(R.string.transfer_use_destination, destCode) else stringResource(R.string.transfer_choose_destination),
            {
                submitted = true
                if (dest != null && vm.reason.isNotBlank()) vm.flush { nav.navigate(Routes.moveReview(vm.localId)) }
            }, primaryEnabled = dest != null,
            hint = if (dest == null) stringResource(R.string.transfer_destination_hint) else null,
        )
    }) { padding ->
        PageColumn(padding) {
            item { StepIndicator(transferSteps.map { stringResource(it) }, 1) }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.field_source_location), lines.firstOrNull()?.sourceLocationCode ?: "—")
                    KeyValue(stringResource(R.string.transfer_moving), "${boxText(need)} · ${pcsText(lines.sumOf { it.actualPcs })}", emphasis = true)
                }
            }
            item { ReasonField(stringResource(R.string.field_reason_transfer), vm, submitted, listOf(R.string.reason_transfer_reorganize, R.string.reason_transfer_free_space)) }
            item {
                SectionTitle(stringResource(R.string.field_destination_location), trailing = {
                    TextButton(onClick = { nav.navigate(Routes.scan(ScanPurpose.LOCATION.name)) }) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                        Text(stringResource(R.string.transfer_scan_destination))
                    }
                })
            }
            val options = locations.filter { it.id != source }
            items(options.size, key = { options[it].id }) { i ->
                val l = options[i]
                val free = projection?.free(l) ?: (l.capacitySlots - l.occupiedSlots)
                val allowed = l.allowedProductIds.isBlank() || productIds.all { it in l.allowedProductIds.split(',') }
                val disabled = when {
                    !l.active -> stringResource(R.string.location_inactive)
                    !allowed -> stringResource(R.string.location_product_not_allowed)
                    free < need -> stringResource(R.string.location_not_enough, free)
                    else -> null
                }
                val onClick: (() -> Unit)? = if (disabled == null) { { vm.setDestination(l) } } else null
                SanovaCard(onClick = onClick, selected = l.id == dest) {
                    Text(l.code, style = MaterialTheme.typography.titleMedium,
                        color = if (disabled == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(disabled ?: stringResource(R.string.location_free_slots, free), style = MaterialTheme.typography.bodySmall,
                        color = if (disabled == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun MoveReviewScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    var saving by rememberSaveable { mutableStateOf(false) }
    val receipt = r ?: return
    val isTransfer = receipt.type == ReceiptType.TRANSFER.wire
    ScreenScaffold(stringResource(if (isTransfer) R.string.transfer_review_title else R.string.issue_review_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(if (isTransfer) R.string.transfer_save else R.string.issue_save), {
            saving = true
            vm.complete { nav.navigate(Routes.saved(vm.localId)) { popUpTo(Routes.HOME) } }.invokeOnCompletion { saving = false }
        }, loading = saving,
            secondaryText = stringResource(if (isTransfer) R.string.transfer_change_destination else R.string.issue_edit_selection),
            onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding) {
            if (isTransfer) item { StepIndicator(transferSteps.map { stringResource(it) }, 2) }
            if (vm.issues.isNotEmpty()) item {
                Banner(BannerKind.ERROR, stringResource(R.string.review_fix_title), vm.issues.map { "• " + issueText(it, lines) }.joinToString("\n"))
            }
            if (isTransfer) {
                val src = locations.firstOrNull { it.id == lines.firstOrNull()?.sourceLocationId }
                val dst = locations.firstOrNull { it.id == lines.firstOrNull()?.destLocationId }
                item {
                    SanovaCard {
                        Text(stringResource(R.string.transfer_source), style = MaterialTheme.typography.titleMedium)
                        if (src != null) {
                            val now = projection?.occupancy?.get(src.id) ?: src.occupiedSlots
                            KeyValue(stringResource(R.string.field_source_location), src.code)
                            KeyValue(stringResource(R.string.transfer_current_to_projected), stringResource(R.string.slots_change, now, now - lines.size, src.capacitySlots))
                        }
                    }
                }
                item {
                    SanovaCard {
                        Text(stringResource(R.string.transfer_destination), style = MaterialTheme.typography.titleMedium)
                        if (dst != null) {
                            val now = projection?.occupancy?.get(dst.id) ?: dst.occupiedSlots
                            KeyValue(stringResource(R.string.field_destination_location), dst.code)
                            KeyValue(stringResource(R.string.transfer_current_to_projected), stringResource(R.string.slots_change, now, now + lines.size, dst.capacitySlots))
                        }
                        Text(stringResource(R.string.transfer_projected_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    SanovaCard {
                        KeyValue(stringResource(R.string.receipt_field_creator), vm.creator)
                        KeyValue(stringResource(R.string.receipt_field_date), Fmt.date(receipt.businessDate))
                        KeyValue(stringResource(R.string.receipt_field_reason), receipt.reason.ifBlank { "—" })
                        KeyValue(stringResource(R.string.receipt_field_total), "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}", emphasis = true)
                    }
                }
            } else item {
                SanovaCard {
                    KeyValue(stringResource(R.string.field_department_receive), departments.firstOrNull { it.id == receipt.departmentId }?.name ?: "—")
                    KeyValue(stringResource(R.string.receipt_field_creator), vm.creator)
                    KeyValue(stringResource(R.string.field_issue_date), Fmt.date(receipt.businessDate))
                    KeyValue(stringResource(R.string.issue_sources), lines.mapNotNull { it.sourceLocationCode }.distinct().joinToString(", ").ifEmpty { "—" })
                    KeyValue(stringResource(R.string.receipt_field_reason), receipt.reason.ifBlank { "—" })
                    KeyValue(stringResource(R.string.receipt_field_total), "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}", emphasis = true)
                }
            }
            item { SectionTitle(stringResource(if (isTransfer) R.string.receipt_lines_title else R.string.issue_lines_title)) }
            items(lines.size, key = { lines[it].lineId }) { i ->
                val l = lines[i]
                BoxRow(l.boxCode, l.productCode, l.actualPcs,
                    if (isTransfer) "${l.sourceLocationCode ?: "—"} → ${l.destLocationCode ?: "—"}" else l.sourceLocationCode,
                    receivedDate = l.receivedDate, note = l.afterOperationId?.let { stringResource(R.string.projected_dependency) })
            }
            if (!isTransfer) item {
                Text(stringResource(R.string.issue_full_box_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
