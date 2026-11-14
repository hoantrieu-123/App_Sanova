@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.inbound

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.InboundGroupEntity
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.ProductEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.CompleteResult
import com.sanova.wms.core.data.repo.Issue
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BoxCode
import com.sanova.wms.core.domain.BoxCodeRange
import com.sanova.wms.core.domain.BusinessCalendar
import com.sanova.wms.core.domain.Limits
import com.sanova.wms.core.domain.Projection
import com.sanova.wms.core.domain.RangeResult
import com.sanova.wms.feature.scan.ScanHit
import com.sanova.wms.feature.scan.ScanPurpose
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.NumberInput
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
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.nav.SCAN_RESULT_KEY
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Thuộc tính chung của một nhóm (dải mã). Chỉ sao chép thuộc tính thực sự chung vào các dòng. */
data class GroupForm(
    val groupId: String = UUID.randomUUID().toString(),
    val batchId: String = UUID.randomUUID().toString(),
    val productId: String? = null,
    val receivedDate: LocalDate? = null,
    val receivedFromLabel: Boolean = false,
    val shelvedDate: LocalDate? = null,
    val externalBatchCode: String = "",
    val packSize: String = "",
    val shelfId: String? = null,
    val locationId: String? = null,
    val firstBoxCode: String = "",
    val boxCount: String = "",
    val sortOrder: Int = 0,
)

data class GroupPreview(val range: RangeResult?, val totalPcs: Int, val freeSlots: Int?, val conflicts: List<String>)

@HiltViewModel
class InboundViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repo: ReceiptRepository,
    catalog: CatalogRepository,
    session: SessionManager,
) : ViewModel() {
    val localId: String = savedState["localId"] ?: ""
    private val active = session.active
    val creator = "${active?.account?.employeeCode ?: ""} · ${active?.account?.displayName ?: ""}"
    val today: LocalDate = BusinessCalendar.today(active?.warehouse?.timeZone)
    val receipt = repo.receipt(localId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val lines = repo.lines(localId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val groups = repo.groups(localId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val shelves = catalog.shelves(active?.warehouse?.warehouseId ?: "").stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(active?.warehouse?.warehouseId ?: "").stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val projection = catalog.projection(active?.account?.id ?: "", active?.warehouse?.warehouseId ?: "").stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var form by mutableStateOf(GroupForm())
        private set
    var reason by mutableStateOf("")
        private set
    var submitted by mutableStateOf(false)
    var issues by mutableStateOf<List<Issue>>(emptyList())
        private set
    var scanField: String?
        get() = savedState["scanField"]
        set(v) { savedState["scanField"] = v }
    private var persistJob: Job? = null
    private var loaded = false

    init {
        viewModelScope.launch {
            val r = receipt.first { it != null }!!
            reason = r.reason
            val gs = repo.groupsNow(localId)
            val editing = savedState.get<String>("groupId")?.let { id -> gs.firstOrNull { it.groupId == id } } ?: gs.lastOrNull { !it.generated }
            if (editing != null) form = editing.toForm(locations.value)
            else form = GroupForm(sortOrder = gs.size, receivedDate = null, shelvedDate = today)
            loaded = true
        }
    }

    private fun InboundGroupEntity.toForm(locs: List<LocationEntity>) = GroupForm(
        groupId, batchId, productId, receivedDate?.let(LocalDate::parse), false, shelvedDate?.let(LocalDate::parse), externalBatchCode ?: "",
        packSize?.toString() ?: "", shelfId ?: locationId?.let { id -> locs.firstOrNull { it.id == id }?.shelfId }, locationId, firstBoxCode,
        boxCount?.toString() ?: "", sortOrder,
    )

    fun update(f: (GroupForm) -> GroupForm) {
        form = f(form)
        schedulePersist()
    }

    fun updateReason(v: String) {
        reason = v.take(Limits.MAX_REASON)
        schedulePersist()
    }

    private fun schedulePersist() {
        if (!loaded) return
        persistJob?.cancel()
        persistJob = viewModelScope.launch { delay(400); persist() }
    }

    suspend fun persist() {
        val f = form
        repo.upsertGroup(InboundGroupEntity(
            f.groupId, localId, f.productId, f.receivedDate?.toString(), f.shelvedDate?.toString(), f.externalBatchCode.ifBlank { null }, f.batchId,
            f.packSize.toIntOrNull(), f.shelfId, f.locationId, BoxCode.normalizeRaw(f.firstBoxCode), f.boxCount.toIntOrNull(),
            groups.value.firstOrNull { it.groupId == f.groupId }?.generated ?: false, f.sortOrder,
        ))
        repo.updateDraft(localId) { it.copy(reason = reason) }
    }

    fun product(): ProductEntity? = products.value.firstOrNull { it.id == form.productId }

    fun selectProduct(p: ProductEntity) = update { it.copy(productId = p.id, packSize = it.packSize.ifEmpty { p.defaultPackSize.toString() }, locationId = null) }

    /** Kết quả quét: nhãn box đầu cho mã/sản phẩm/ngày nhập lô (nguồn: nhãn) — chỉ là ứng viên, vẫn kiểm tra danh mục. */
    fun onScan(hits: List<ScanHit>) {
        val hit = hits.firstOrNull() ?: return
        when (scanField) {
            "product" -> hit.productId?.let { pid -> products.value.firstOrNull { it.id == pid }?.let { selectProduct(it) } }
            else -> update {
                val p = products.value.firstOrNull { pr -> pr.id == hit.productId }
                it.copy(
                    firstBoxCode = hit.code,
                    productId = it.productId ?: hit.productId,
                    packSize = it.packSize.ifEmpty { p?.defaultPackSize?.toString() ?: "" },
                    receivedDate = it.receivedDate ?: hit.labelDate?.let(LocalDate::parse),
                    receivedFromLabel = it.receivedDate == null && hit.labelDate != null,
                )
            }
        }
        scanField = null
    }

    /** Số chỗ còn trống dự kiến của vị trí, trừ chỗ mà các nhóm khác trong cùng phiếu đã dùng. */
    fun freeSlots(loc: LocationEntity, proj: Projection?): Int {
        val usedByOthers = lines.value.count { it.destLocationId == loc.id && it.groupId != form.groupId }
        return (proj?.free(loc) ?: (loc.capacitySlots - loc.occupiedSlots)) - usedByOthers
    }

    fun preview(): GroupPreview {
        val f = form
        val count = f.boxCount.toIntOrNull()
        val first = BoxCode.parseOrNull(f.firstBoxCode)
        val range = if (first != null && count != null) BoxCodeRange.generate(first, count) else null
        val pack = f.packSize.toIntOrNull() ?: 0
        val loc = locations.value.firstOrNull { it.id == f.locationId }
        val proj = projection.value
        val conflicts = (range as? RangeResult.Ok)?.codes?.map { it.value }?.filter { code ->
            proj?.byCode(code) != null || lines.value.any { it.boxCode == code && it.groupId != f.groupId }
        } ?: emptyList()
        return GroupPreview(range, (count ?: 0) * pack, loc?.let { freeSlots(it, proj) }, conflicts)
    }

    /** Lỗi từng trường; trả map trống khi hợp lệ để sinh chi tiết. */
    fun fieldErrors(): Map<String, String> {
        val f = form
        val e = mutableMapOf<String, String>()
        val product = product()
        if (product == null) e["product"] = "PRODUCT_NOT_FOUND"
        if (f.receivedDate == null) e["receivedDate"] = "INVALID_DATE"
        if (f.shelvedDate == null || (f.receivedDate != null && f.shelvedDate.isBefore(f.receivedDate))) e["shelvedDate"] = "INVALID_DATE"
        val pack = f.packSize.toIntOrNull()
        if (pack == null || pack <= 0 || pack > Limits.MAX_PACK) e["packSize"] = "INVALID_QUANTITY"
        val count = f.boxCount.toIntOrNull()
        if (count == null || count <= 0) e["boxCount"] = "INVALID_QUANTITY"
        val first = BoxCode.parse(f.firstBoxCode)
        if (first is com.sanova.wms.core.domain.BoxCodeResult.Err) e["firstBoxCode"] = first.error
        else if (first is com.sanova.wms.core.domain.BoxCodeResult.Ok && product != null && first.code.prefix != product.boxPrefix) e["firstBoxCode"] = "BOX_PREFIX_MISMATCH"
        if (f.locationId == null) e["location"] = "LOCATION_REQUIRED"
        if (reason.isBlank()) e["reason"] = "REASON_REQUIRED"
        val p = preview()
        (p.range as? RangeResult.Err)?.let { e["boxCount"] = it.error }
        if (p.conflicts.isNotEmpty()) e["firstBoxCode"] = "BOX_CODE_EXISTS"
        val loc = locations.value.firstOrNull { it.id == f.locationId }
        if (loc != null && count != null && p.freeSlots != null && count > p.freeSlots) e["location"] = "LOCATION_FULL"
        if (loc != null && product != null && loc.allowedProductIds.isNotBlank() && product.id !in loc.allowedProductIds.split(',')) e["location"] = "PRODUCT_NOT_ALLOWED"
        if (loc != null && !loc.active) e["location"] = "LOCATION_INACTIVE"
        return e
    }

    fun generate(onDone: () -> Unit) {
        submitted = true
        if (fieldErrors().isNotEmpty()) return
        val f = form
        val range = preview().range as? RangeResult.Ok ?: return
        viewModelScope.launch {
            persist()
            val group = repo.groupsNow(localId).first { it.groupId == f.groupId }
            repo.generateGroup(localId, group, range.codes, product()!!, locations.value.first { it.id == f.locationId })
            onDone()
        }
    }

    fun newGroup() {
        viewModelScope.launch {
            persist()
            form = GroupForm(sortOrder = groups.value.size, shelvedDate = form.shelvedDate ?: today)
            submitted = false
            persist()
        }
    }

    fun editGroup(groupId: String) {
        val g = groups.value.firstOrNull { it.groupId == groupId } ?: return
        form = g.toForm(locations.value)
        savedState["groupId"] = groupId
    }

    fun addLoose(code: String, pcs: Int, note: String, onError: (String) -> Unit, onDone: () -> Unit) {
        val group = groups.value.firstOrNull { it.groupId == form.groupId && it.generated } ?: groups.value.lastOrNull { it.generated }
            ?: return onError("LINES_REQUIRED")
        val product = products.value.firstOrNull { it.id == group.productId } ?: return onError("PRODUCT_NOT_FOUND")
        val parsed = BoxCode.parseOrNull(code) ?: return onError("INVALID_BOX_CODE")
        if (parsed.prefix != product.boxPrefix) return onError("BOX_PREFIX_MISMATCH")
        if (projection.value?.byCode(parsed.value) != null || lines.value.any { it.boxCode == parsed.value }) return onError("BOX_CODE_EXISTS")
        val pack = group.packSize ?: product.defaultPackSize
        if (pcs <= 0) return onError("INVALID_QUANTITY")
        if (pcs > pack) return onError("PCS_EXCEEDS_PACK_SIZE")
        val loc = locations.value.firstOrNull { it.id == group.locationId } ?: return onError("LOCATION_REQUIRED")
        if (freeSlots(loc, projection.value) - lines.value.count { it.destLocationId == loc.id && it.groupId == form.groupId } < 1) return onError("LOCATION_FULL")
        viewModelScope.launch { repo.addLooseLine(localId, group, product, loc, parsed, pcs, pack, note); onDone() }
    }

    fun updateLine(lineId: String, pcs: Int, note: String) = viewModelScope.launch { repo.updateLine(localId, lineId, pcs, note) }
    fun deleteLines(ids: List<String>) = viewModelScope.launch { repo.deleteLines(localId, ids) }
    fun deleteGroup(groupId: String) = viewModelScope.launch { repo.deleteGroup(localId, groupId) }

    fun complete(onSaved: () -> Unit) = viewModelScope.launch {
        persist()
        val proj = projection.value ?: return@launch
        when (val r = repo.complete(localId, proj, locations.value.associateBy { it.id })) {
            is CompleteResult.Saved -> onSaved()
            is CompleteResult.Invalid -> issues = r.issues
        }
    }

    suspend fun isEmptyDraft(): Boolean = lines.value.isEmpty() && form.productId == null && form.firstBoxCode.isBlank() && reason.isBlank()
    fun discard(onDone: () -> Unit) = viewModelScope.launch { repo.deleteDraft(localId); onDone() }
}

@Composable
fun InboundFormScreen(nav: NavController, vm: InboundViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val lines by vm.lines.collectAsState()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val savedMsg = stringResource(R.string.draft_saved)
    val scanResult = nav.currentBackStackEntry?.savedStateHandle?.getStateFlow<ArrayList<String>?>(SCAN_RESULT_KEY, null)?.collectAsState()
    LaunchedEffect(scanResult?.value) {
        scanResult?.value?.let { raw ->
            vm.onScan(raw.map { ScanHit.decode(it) })
            nav.currentBackStackEntry?.savedStateHandle?.remove<ArrayList<String>>(SCAN_RESULT_KEY)
        }
    }
    val f = vm.form
    val errors = if (vm.submitted) vm.fieldErrors() else emptyMap()
    val product = vm.product()
    val preview = vm.preview()
    BackHandler { scope.launch { if (vm.isEmptyDraft()) vm.discard { nav.popBackStack() } else leaving = true } }
    ScreenScaffold(stringResource(R.string.uc_inbound), onBack = { scope.launch { if (vm.isEmptyDraft()) vm.discard { nav.popBackStack() } else leaving = true } },
        snackbar = snackbar, bottomBar = {
            BottomActions(stringResource(R.string.inbound_generate), { vm.generate { nav.navigate(Routes.inboundReview(vm.localId)) } },
                secondaryText = stringResource(R.string.common_save_draft), onSecondary = { scope.launch { vm.persist(); snackbar.showSnackbar(savedMsg) } })
        }) { padding ->
        PageColumn(padding) {
            item {
                Text(stringResource(R.string.receipt_creator_readonly, vm.creator), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StepIndicator(listOf(stringResource(R.string.step_info), stringResource(R.string.step_review)), 0)
            }
            if (lines.isNotEmpty()) item {
                Banner(BannerKind.INFO, stringResource(R.string.inbound_groups_existing, vm.groups.value.count { it.generated }, lines.size),
                    actionText = stringResource(R.string.inbound_view_review), onAction = { nav.navigate(Routes.inboundReview(vm.localId)) })
            }
            item {
                SelectorField(stringResource(R.string.field_product), product?.let { "${it.canonicalCode} · ${it.boxPrefix}" }, { picker = "product" }, required = true,
                    error = errors["product"]?.let { stringResource(R.string.inbound_err_product) })
            }
            item {
                OutlinedButton(onClick = { vm.scanField = "firstBox"; nav.navigate(Routes.scan(ScanPurpose.NEW_BOX.name)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                    Text("  " + stringResource(R.string.inbound_scan_first_label))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    DateInput(stringResource(R.string.field_received_date), f.receivedDate, { d -> vm.update { it.copy(receivedDate = d, receivedFromLabel = false) } },
                        Modifier.weight(1f), required = true, maxDate = vm.today, error = errors["receivedDate"]?.let { stringResource(R.string.inbound_err_received) })
                    DateInput(stringResource(R.string.field_shelved_date), f.shelvedDate, { d -> vm.update { it.copy(shelvedDate = d) } }, Modifier.weight(1f), required = true,
                        maxDate = vm.today, minDate = f.receivedDate, error = errors["shelvedDate"]?.let { stringResource(R.string.inbound_err_shelved) })
                }
                if (f.receivedFromLabel) Text(stringResource(R.string.inbound_received_from_label), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item { TextInput(stringResource(R.string.field_batch_code), f.externalBatchCode, { v -> vm.update { it.copy(externalBatchCode = v.take(64)) } },
                supporting = stringResource(R.string.field_batch_code_hint)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    NumberInput(stringResource(R.string.field_box_count), f.boxCount, { v -> vm.update { it.copy(boxCount = v) } }, Modifier.weight(1f), required = true,
                        error = errors["boxCount"]?.let { errorText(it) })
                    TextInput(stringResource(R.string.field_first_box), f.firstBoxCode, { v -> vm.update { it.copy(firstBoxCode = v.uppercase().take(16)) } }, Modifier.weight(1f),
                        required = true, error = errors["firstBoxCode"]?.let { code -> errorText(code, mapOf("code" to (preview.conflicts.firstOrNull() ?: f.firstBoxCode),
                            "expectedPrefix" to (product?.boxPrefix ?: ""))) },
                        trailing = {
                            IconButton(onClick = { vm.scanField = "firstBox"; nav.navigate(Routes.scan(ScanPurpose.NEW_BOX.name)) }) {
                                Icon(Icons.Filled.QrCodeScanner, contentDescription = stringResource(R.string.cd_scan_box))
                            }
                        })
                }
            }
            item {
                val last = (preview.range as? com.sanova.wms.core.domain.RangeResult.Ok)?.last?.value ?: ""
                TextInput(stringResource(R.string.field_last_box), last, {}, readOnly = true, supporting = stringResource(R.string.field_last_box_hint))
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SelectorField(stringResource(R.string.field_shelf), shelves.firstOrNull { it.id == f.shelfId }?.code, { picker = "shelf" }, Modifier.weight(1f), required = true,
                        error = if (errors["location"] != null && f.shelfId == null) stringResource(R.string.err_location_required) else null)
                    SelectorField(stringResource(R.string.field_tier), locations.firstOrNull { it.id == f.locationId }?.tierName, { picker = "tier" }, Modifier.weight(1f),
                        required = true, enabled = f.shelfId != null,
                        error = errors["location"]?.let { code -> errorText(code, mapOf("location" to (locations.firstOrNull { it.id == f.locationId }?.code ?: ""),
                            "free" to "${preview.freeSlots ?: 0}", "need" to f.boxCount)) },
                        supporting = locations.firstOrNull { it.id == f.locationId }?.let { stringResource(R.string.location_free_slots, vm.freeSlots(it, projection)) })
                }
            }
            item {
                NumberInput(stringResource(R.string.field_pack_size), f.packSize, { v -> vm.update { it.copy(packSize = v) } }, required = true,
                    error = errors["packSize"]?.let { errorText(it) }, supporting = product?.let { stringResource(R.string.field_pack_default, it.defaultPackSize) })
            }
            item { PreviewCard(preview) }
            item {
                TextInput(stringResource(R.string.field_reason_inbound), vm.reason, { vm.updateReason(it) }, required = true, singleLine = false, minLines = 2,
                    error = errors["reason"]?.let { stringResource(R.string.err_reason_required) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(R.string.reason_supplier, R.string.reason_new_batch, R.string.reason_back_from_dept).forEach { id ->
                        val text = stringResource(id)
                        AssistChip(onClick = { vm.updateReason(text) }, label = { Text(text) })
                    }
                }
            }
        }
    }
    when (picker) {
        "product" -> SelectorSheet(stringResource(R.string.field_product), products.filter { it.active }.map {
            SelectorOption(it.id, it.canonicalCode, stringResource(R.string.product_codes, it.boxPrefix, it.shortCode), search = "${it.canonicalCode} ${it.shortCode} ${it.boxPrefix} ${it.name}")
        }, f.productId, { o -> products.firstOrNull { it.id == o.id }?.let(vm::selectProduct); picker = null }, { picker = null }, searchable = true)
        "shelf" -> SelectorSheet(stringResource(R.string.field_shelf), shelves.filter { it.active }.map { s ->
            val locs = locations.filter { it.shelfId == s.id && it.active }
            SelectorOption(s.id, s.code, stringResource(R.string.shelf_free_summary, locs.size, locs.sumOf { vm.freeSlots(it, projection).coerceAtLeast(0) }))
        }, f.shelfId, { o -> vm.update { it.copy(shelfId = o.id, locationId = if (it.shelfId == o.id) it.locationId else null) }; picker = null }, { picker = null })
        "tier" -> {
            val count = f.boxCount.toIntOrNull() ?: 1
            SelectorSheet(stringResource(R.string.field_tier), locations.filter { it.shelfId == f.shelfId }.map { l ->
                val free = vm.freeSlots(l, projection)
                val allowed = l.allowedProductIds.isBlank() || product == null || product.id in l.allowedProductIds.split(',')
                val reason = when {
                    !l.active -> stringResource(R.string.location_inactive)
                    !allowed -> stringResource(R.string.location_product_not_allowed)
                    free < count -> stringResource(R.string.location_not_enough, free)
                    else -> null
                }
                SelectorOption(l.id, l.tierName, stringResource(R.string.location_slots, l.code, free, l.capacitySlots), enabled = reason == null, reason = reason)
            }, f.locationId, { o -> vm.update { it.copy(locationId = o.id) }; picker = null }, { picker = null })
        }
    }
    if (leaving) UnsavedChangesDialog(onKeepEditing = { leaving = false },
        onSaveDraft = { leaving = false; scope.launch { vm.persist(); nav.popBackStack() } },
        onDiscard = { leaving = false; vm.discard { nav.popBackStack() } })
}

@Composable
private fun PreviewCard(p: GroupPreview) {
    SanovaCard {
        Text(stringResource(R.string.inbound_preview_title), style = MaterialTheme.typography.titleMedium)
        val ok = p.range as? RangeResult.Ok
        KeyValue(stringResource(R.string.inbound_preview_range), ok?.let { "${it.first.value} → ${it.last.value}" } ?: "—")
        KeyValue(stringResource(R.string.inbound_preview_lines), ok?.let { boxText(it.codes.size) } ?: "—")
        KeyValue(stringResource(R.string.inbound_preview_total), if (ok != null && p.totalPcs > 0) pcsText(p.totalPcs) else "—")
        KeyValue(stringResource(R.string.inbound_preview_slots), ok?.let { stringResource(R.string.inbound_preview_slots_value, it.codes.size, p.freeSlots?.toString() ?: "—") } ?: "—")
        if (p.conflicts.isNotEmpty()) Text(stringResource(R.string.inbound_preview_conflicts, p.conflicts.joinToString(", ")),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.inbound_preview_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun InboundReviewScreen(nav: NavController, vm: InboundViewModel = hiltViewModel()) {
    val lines by vm.lines.collectAsState()
    val groups by vm.groups.collectAsState()
    val products by vm.products.collectAsState()
    val locations by vm.locations.collectAsState()
    val selected = remember { mutableStateListOf<String>() }
    var looseOpen by rememberSaveable { mutableStateOf(false) }
    var editLine by remember { mutableStateOf<ReceiptLineEntity?>(null) }
    ScreenScaffold(stringResource(R.string.inbound_review_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.inbound_save), {
            vm.complete { nav.navigate(Routes.saved(vm.localId)) { popUpTo(Routes.HOME) } }
        }, primaryEnabled = lines.isNotEmpty(), secondaryText = stringResource(R.string.common_edit_info), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding) {
            item { StepIndicator(listOf(stringResource(R.string.step_info), stringResource(R.string.step_review)), 1) }
            if (vm.issues.isNotEmpty()) item {
                Banner(BannerKind.ERROR, stringResource(R.string.review_fix_title), vm.issues.map { "• " + issueText(it, lines) }.joinToString("\n"))
            }
            // Tóm tắt theo nhóm và tổng phiếu (không giữ một nhãn sản phẩm duy nhất khi có nhiều nhóm).
            groups.filter { it.generated }.forEach { g ->
                item {
                    val gl = lines.filter { it.groupId == g.groupId }
                    val p = products.firstOrNull { it.id == g.productId }
                    SanovaCard {
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text("${p?.canonicalCode ?: "?"} · ${locations.firstOrNull { it.id == g.locationId }?.code ?: ""}", style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.inbound_group_dates, Fmt.date(g.receivedDate), Fmt.date(g.shelvedDate)), style = MaterialTheme.typography.bodySmall)
                                Text("${boxText(gl.size)} · ${pcsText(gl.sumOf { it.actualPcs })}", style = MaterialTheme.typography.bodyMedium)
                            }
                            IconButton(onClick = { vm.editGroup(g.groupId); nav.popBackStack() }) {
                                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.inbound_edit_group))
                            }
                            IconButton(onClick = { vm.deleteGroup(g.groupId) }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.inbound_delete_group)) }
                        }
                    }
                }
            }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.inbound_total_receipt), "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}", emphasis = true)
                    KeyValue(stringResource(R.string.inbound_total_slots), stringResource(R.string.unit_slots, lines.size))
                }
            }
            item { SectionTitle(stringResource(R.string.receipt_lines_title)) }
            items(lines.size, key = { lines[it].lineId }) { i ->
                val l = lines[i]
                BoxRow(l.boxCode, l.productCode, l.actualPcs, l.destLocationCode, receivedDate = l.receivedDate,
                    note = listOfNotNull(if (l.actualPcs != l.packSize) stringResource(R.string.line_partial, l.packSize) else null, l.note).joinToString(" · ").ifEmpty { null },
                    selected = l.lineId in selected, onToggle = { if (l.lineId in selected) selected.remove(l.lineId) else selected.add(l.lineId) },
                    trailing = { androidx.compose.material3.TextButton(onClick = { editLine = l }) { Text(stringResource(R.string.common_edit)) } })
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (selected.isNotEmpty()) OutlinedButton(onClick = { vm.deleteLines(selected.toList()); selected.clear() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.inbound_delete_selected, selected.size))
                    }
                    OutlinedButton(onClick = { vm.newGroup(); nav.popBackStack() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.inbound_add_group))
                    }
                    OutlinedButton(onClick = { looseOpen = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.inbound_add_loose))
                    }
                }
            }
        }
    }
    if (looseOpen) LooseLineSheet(vm, onDismiss = { looseOpen = false })
    editLine?.let { l -> LineEditSheet(l, onSave = { pcs, note -> vm.updateLine(l.lineId, pcs, note); editLine = null }, onDismiss = { editLine = null }) }
}

@Composable
fun issueText(i: Issue, lines: List<ReceiptLineEntity>): String {
    val box = lines.firstOrNull { it.lineId == i.lineId }?.boxCode
    val text = errorText(i.code, i.params)
    return if (box != null && !text.contains(box)) "$box: $text" else text
}

/** M042: dòng hàng lẻ là một container riêng, có PCS thực tế (ô số, không phải dropdown). */
@Composable
private fun LooseLineSheet(vm: InboundViewModel, onDismiss: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var pcs by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val group = vm.groups.value.lastOrNull { it.generated }
    val product = vm.products.value.firstOrNull { it.id == group?.productId }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = Spacing.lg).padding(bottom = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.inbound_loose_title), style = MaterialTheme.typography.titleLarge)
            TextInput(stringResource(R.string.field_product), product?.canonicalCode ?: "—", {}, readOnly = true)
            NumberInput(stringResource(R.string.field_actual_pcs), pcs, { pcs = it }, required = true,
                supporting = stringResource(R.string.field_pack_value, group?.packSize ?: product?.defaultPackSize ?: 0))
            TextInput(stringResource(R.string.field_box_code_new), code, { code = it.uppercase().take(16) }, required = true)
            TextInput(stringResource(R.string.field_line_note), note, { note = it.take(500) }, singleLine = false, supporting = stringResource(R.string.field_line_note_hint))
            error?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(onClick = { vm.addLoose(code, pcs.toIntOrNull() ?: 0, note, { error = it }, onDismiss) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.inbound_loose_add))
            }
        }
    }
}

/** D01: ghi chú box chỉ là ghi chú; PCS đủ điều kiện nhập do nhân viên nhập/xác nhận ở trường actualPcs. */
@Composable
private fun LineEditSheet(line: ReceiptLineEntity, onSave: (Int, String) -> Unit, onDismiss: () -> Unit) {
    var pcs by rememberSaveable { mutableStateOf(line.actualPcs.toString()) }
    var note by rememberSaveable { mutableStateOf(line.note ?: "") }
    val value = pcs.toIntOrNull()
    val error = when {
        value == null || value <= 0 -> stringResource(R.string.err_invalid_quantity)
        value > line.packSize -> stringResource(R.string.err_pcs_exceeds_pack)
        else -> null
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = Spacing.lg).padding(bottom = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.line_edit_title, line.boxCode), style = MaterialTheme.typography.titleLarge)
            KeyValue(stringResource(R.string.field_product), line.productCode)
            KeyValue(stringResource(R.string.field_pack_size), stringResource(R.string.unit_pcs_per_box, line.packSize))
            NumberInput(stringResource(R.string.field_actual_pcs), pcs, { pcs = it }, required = true, error = error)
            TextInput(stringResource(R.string.field_line_note), note, { note = it.take(500) }, singleLine = false, minLines = 2,
                supporting = stringResource(R.string.field_line_note_hint))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.common_cancel)) }
                Button(onClick = { onSave(value ?: line.actualPcs, note) }, enabled = error == null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.common_save))
                }
            }
        }
    }
}
