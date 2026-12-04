@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.inbound

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.sanova.wms.core.domain.PackSizes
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
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.NumberInput
import com.sanova.wms.ui.components.PackSizeField
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.PrimaryButton
import com.sanova.wms.ui.components.ReceiptConfirmDialog
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.SanovaDialog
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SecondaryButton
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
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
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

/** Giá trị "Tất cả" của ô Tầng: box được xếp lần lượt từ tầng 1 đến tầng cuối của kệ đã chọn, đầy tầng này mới sang tầng sau. */
const val ALL_TIERS = "ALL"

/** Một tầng nhận được (đang dùng, cho phép sản phẩm) và số chỗ còn trống của nó. */
data class TierSlot(val location: LocationEntity, val free: Int)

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
            // Quét nhãn box ở ô Sản phẩm (nhãn có mã + mùi + ngày): chọn sản phẩm, và nếu đây là box mới chưa có trên máy
            // thì điền luôn Mã box đầu (khi còn trống) và Ngày nhập lô (khi còn trống, nguồn: nhãn).
            "product" -> hit.productId?.let { pid -> products.value.firstOrNull { it.id == pid } }?.let { p ->
                val code = BoxCode.parseOrNull(hit.code)?.value
                val isNewBox = code != null && projection.value?.byCode(code) == null && lines.value.none { it.boxCode == code }
                update {
                    it.copy(
                        productId = p.id,
                        packSize = it.packSize.ifEmpty { p.defaultPackSize.toString() },
                        locationId = if (it.productId == p.id) it.locationId else null,
                        firstBoxCode = if (isNewBox && it.firstBoxCode.isBlank()) code else it.firstBoxCode,
                        receivedDate = if (isNewBox) it.receivedDate ?: hit.labelDate?.let(LocalDate::parse) else it.receivedDate,
                        receivedFromLabel = if (isNewBox && it.receivedDate == null && hit.labelDate != null) true else it.receivedFromLabel,
                    )
                }
            }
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

    /** Các tầng của kệ nhận được sản phẩm (đang dùng, đúng sản phẩm được phép), theo thứ tự tầng 1 → cuối. */
    fun eligibleTiers(shelfId: String?, product: ProductEntity?, proj: Projection?): List<TierSlot> =
        locations.value.filter { l ->
            l.shelfId == shelfId && l.active && (l.allowedProductIds.isBlank() || product == null || product.id in l.allowedProductIds.split(','))
        }.sortedWith(compareBy<LocationEntity>({ it.sortOrder }, { it.tierCode })).map { TierSlot(it, freeSlots(it, proj).coerceAtLeast(0)) }

    /** "Tất cả": vị trí của từng box theo thứ tự (lấp tầng 1 trước, rồi tầng 2…); null khi cả kệ không đủ chỗ. */
    fun allTiersPlan(shelfId: String?, product: ProductEntity?, count: Int, proj: Projection?): List<LocationEntity>? {
        val plan = mutableListOf<LocationEntity>()
        for (t in eligibleTiers(shelfId, product, proj)) {
            repeat(minOf(t.free, count - plan.size)) { plan += t.location }
            if (plan.size == count) break
        }
        return if (plan.size == count) plan else null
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
        val free = if (f.locationId == ALL_TIERS) eligibleTiers(f.shelfId, product(), proj).sumOf { it.free } else loc?.let { freeSlots(it, proj) }
        return GroupPreview(range, (count ?: 0) * pack, free, conflicts)
    }

    /** Lỗi từng trường; trả map trống khi hợp lệ để sinh chi tiết. */
    fun fieldErrors(): Map<String, String> {
        val f = form
        val e = mutableMapOf<String, String>()
        val product = product()
        if (product == null) e["product"] = "PRODUCT_NOT_FOUND"
        if (f.receivedDate == null) e["receivedDate"] = "INVALID_DATE"
        if (f.shelvedDate == null || (f.receivedDate != null && f.shelvedDate.isBefore(f.receivedDate))) e["shelvedDate"] = "INVALID_DATE"
        if (PackSizes.parse(f.packSize) == null) e["packSize"] = "INVALID_PACK_SIZE"
        val count = f.boxCount.toIntOrNull()
        if (count == null || count <= 0) e["boxCount"] = "INVALID_QUANTITY"
        val first = BoxCode.parse(f.firstBoxCode)
        if (first is com.sanova.wms.core.domain.BoxCodeResult.Err) e["firstBoxCode"] = first.error
        else if (first is com.sanova.wms.core.domain.BoxCodeResult.Ok && product != null && first.code.prefix != product.boxPrefix) e["firstBoxCode"] = "BOX_PREFIX_MISMATCH"
        // Tầng đã chọn có thể vừa bị xóa (kệ bị TL xóa và máy đã tải thay đổi): coi như chưa chọn.
        val allTiers = f.locationId == ALL_TIERS
        if (f.locationId == null || (allTiers && shelves.value.none { it.id == f.shelfId }) || (!allTiers && locations.value.none { it.id == f.locationId }))
            e["location"] = "LOCATION_REQUIRED"
        // Lý do nhập không bắt buộc (yêu cầu 19/11/2026).
        val p = preview()
        (p.range as? RangeResult.Err)?.let { e["boxCount"] = it.error }
        if (p.conflicts.isNotEmpty()) e["firstBoxCode"] = "BOX_CODE_EXISTS"
        if (allTiers && shelves.value.any { it.id == f.shelfId } && count != null && count > 0 && p.freeSlots != null && count > p.freeSlots)
            e["location"] = "LOCATION_FULL"
        val loc = locations.value.firstOrNull { it.id == f.locationId }
        if (loc != null && count != null && p.freeSlots != null && count > p.freeSlots) e["location"] = "LOCATION_FULL"
        if (loc != null && product != null && loc.allowedProductIds.isNotBlank() && product.id !in loc.allowedProductIds.split(',')) e["location"] = "PRODUCT_NOT_ALLOWED"
        if (loc != null && !loc.active) e["location"] = "LOCATION_INACTIVE"
        return e
    }

    /** Bấm "Sinh chi tiết": hiện lỗi từng trường; true khi hợp lệ để mở popup xác nhận. */
    fun validateForGenerate(): Boolean {
        submitted = true
        return fieldErrors().isEmpty()
    }

    fun generate(onDone: () -> Unit) {
        submitted = true
        if (fieldErrors().isNotEmpty()) return
        val f = form
        val range = preview().range as? RangeResult.Ok ?: return
        viewModelScope.launch {
            persist()
            val group = repo.groupsNow(localId).first { it.groupId == f.groupId }
            val placement = if (f.locationId == ALL_TIERS) {
                allTiersPlan(f.shelfId, product(), range.codes.size, projection.value) ?: return@launch
            } else {
                val loc = locations.value.firstOrNull { it.id == f.locationId } ?: return@launch
                List(range.codes.size) { loc }
            }
            repo.generateGroup(localId, group, range.codes, product()!!, placement)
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
        val sameGroup: (LocationEntity) -> Int = { l -> lines.value.count { it.destLocationId == l.id && it.groupId == form.groupId } }
        val loc = if (group.locationId == ALL_TIERS) {
            eligibleTiers(group.shelfId, product, projection.value).firstOrNull { it.free - sameGroup(it.location) >= 1 }?.location
                ?: return onError("LOCATION_FULL")
        } else {
            locations.value.firstOrNull { it.id == group.locationId } ?: return onError("LOCATION_REQUIRED")
        }
        if (freeSlots(loc, projection.value) - sameGroup(loc) < 1) return onError("LOCATION_FULL")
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

/**
 * M036 (lỗi: M046/M047): "Người lập", chỉ báo bước, Sản phẩm (icon quét), Ngày nhập lô | Ngày lên kệ, Số box nhập | Mã box đầu (icon quét),
 * Mã box cuối (chỉ đọc), thẻ "Kiểm tra trước khi sinh", Kệ | Tầng, Quy cách, Lý do nhập; nút "Lưu nháp" + "Sinh chi tiết".
 */
@Composable
fun InboundFormScreen(nav: NavController, vm: InboundViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val lines by vm.lines.collectAsState()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
        bottomBar = {
            // Sinh chi tiết chỉ sau khi nhân viên xem lại toàn bộ thông tin trong popup và bấm "Xác nhận sinh".
            BottomActions(stringResource(R.string.inbound_generate), { if (vm.validateForGenerate()) confirming = true },
                secondaryText = stringResource(R.string.common_save_draft), onSecondary = {
                    scope.launch {
                        vm.persist()
                        nav.navigate(Routes.draftSaved(vm.localId)) { popUpTo(Routes.HOME) }
                    }
                })
        }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                Text(stringResource(R.string.receipt_creator_readonly, vm.creator), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                Spacer(Modifier.height(Spacing.md))
                StepIndicator(listOf(stringResource(R.string.step_info), stringResource(R.string.step_review)), 0)
            }
            if (lines.isNotEmpty()) item {
                Banner(BannerKind.INFO, stringResource(R.string.inbound_groups_existing, vm.groups.value.count { it.generated }, lines.size),
                    actionText = stringResource(R.string.inbound_view_review), onAction = { nav.navigate(Routes.inboundReview(vm.localId)) })
            }
            item {
                SelectorField(stringResource(R.string.field_product), product?.canonicalCode, { picker = "product" }, required = true,
                    error = errors["product"]?.let { stringResource(R.string.inbound_err_product) }, trailingIcon = SanovaIcons.QrScan,
                    onTrailingClick = { vm.scanField = "product"; nav.navigate(Routes.scan(ScanPurpose.PRODUCT.name)) },
                    trailingDescription = stringResource(R.string.cd_scan_product))
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    DateInput(stringResource(R.string.field_received_date), f.receivedDate, { d -> vm.update { it.copy(receivedDate = d, receivedFromLabel = false) } },
                        Modifier.weight(1f), required = true, maxDate = vm.today, error = errors["receivedDate"]?.let { stringResource(R.string.inbound_err_received) })
                    DateInput(stringResource(R.string.field_shelved_date), f.shelvedDate, { d -> vm.update { it.copy(shelvedDate = d) } }, Modifier.weight(1f), required = true,
                        maxDate = vm.today, minDate = f.receivedDate, error = errors["shelvedDate"]?.let { stringResource(R.string.inbound_err_shelved) })
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    NumberInput(stringResource(R.string.field_box_count), f.boxCount, { v -> vm.update { it.copy(boxCount = v) } }, Modifier.weight(1f), required = true,
                        error = errors["boxCount"]?.let { if (f.boxCount.isBlank()) stringResource(R.string.inbound_err_box_count) else errorText(it) })
                    TextInput(stringResource(R.string.field_first_box), f.firstBoxCode, { v -> vm.update { it.copy(firstBoxCode = v.uppercase().take(16)) } }, Modifier.weight(1f),
                        required = true, error = errors["firstBoxCode"]?.let { code ->
                            if (f.firstBoxCode.isBlank()) stringResource(R.string.inbound_err_first_box)
                            else errorText(code, mapOf("code" to (preview.conflicts.firstOrNull() ?: f.firstBoxCode), "expectedPrefix" to (product?.boxPrefix ?: "")))
                        },
                        trailingPadding = 0.dp,
                        trailing = {
                            IconButton(onClick = { vm.scanField = "firstBox"; nav.navigate(Routes.scan(ScanPurpose.NEW_BOX.name)) }, modifier = Modifier.size(48.dp)) {
                                Icon(SanovaIcons.QrScan, contentDescription = stringResource(R.string.cd_scan_box), tint = SanovaColors.OnSurface)
                            }
                        })
                }
            }
            item {
                val last = (preview.range as? RangeResult.Ok)?.last?.value ?: ""
                TextInput(stringResource(R.string.field_last_box), last, {}, readOnly = true)
            }
            item { PreviewCard(preview) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    SelectorField(stringResource(R.string.field_shelf), shelves.firstOrNull { it.id == f.shelfId }?.code, { picker = "shelf" }, Modifier.weight(1f), required = true,
                        error = if (errors["location"] != null && f.shelfId == null) stringResource(R.string.err_location_required) else null)
                    SelectorField(stringResource(R.string.field_tier),
                        if (f.locationId == ALL_TIERS) stringResource(R.string.tier_all) else locations.firstOrNull { it.id == f.locationId }?.tierNumber(),
                        { picker = "tier" }, Modifier.weight(1f), required = true, enabled = f.shelfId != null,
                        error = errors["location"]?.let { code -> errorText(code, mapOf(
                            "location" to (locations.firstOrNull { it.id == f.locationId }?.code ?: shelves.firstOrNull { it.id == f.shelfId }?.code ?: ""),
                            "free" to "${preview.freeSlots ?: 0}", "need" to f.boxCount)) })
                }
            }
            item {
                // Chọn nhanh 48 / 50 PCS/box hoặc gõ số khác; mặc định lấy quy cách của sản phẩm.
                PackSizeField(stringResource(R.string.field_pack_size), f.packSize, { v -> vm.update { it.copy(packSize = v) } }, required = true,
                    error = errors["packSize"]?.let { stringResource(R.string.err_pack_size) })
            }
            item { TextInput(stringResource(R.string.field_batch_code), f.externalBatchCode, { v -> vm.update { it.copy(externalBatchCode = v.take(64)) } }) }
            item {
                TextInput(stringResource(R.string.field_reason_inbound), vm.reason, { vm.updateReason(it) }, singleLine = false, minLines = 3)
            }
        }
    }
    when (picker) {
        "product" -> SelectorSheet(stringResource(R.string.field_product), products.filter { it.active }.map {
            SelectorOption(it.id, it.canonicalCode, stringResource(R.string.product_codes, it.boxPrefix, it.shortCode), search = "${it.canonicalCode} ${it.shortCode} ${it.boxPrefix} ${it.name}")
        }, f.productId, { o -> products.firstOrNull { it.id == o.id }?.let(vm::selectProduct); picker = null }, { picker = null }, searchable = true)
        "shelf" -> {
            // Kệ còn ít chỗ hơn số box nhập (tính trên các tầng nhận được sản phẩm) thì không chọn được.
            val count = f.boxCount.toIntOrNull()?.takeIf { it > 0 } ?: 1
            SelectorSheet(stringResource(R.string.field_shelf), shelves.filter { it.active }.map { s ->
                val tiers = vm.eligibleTiers(s.id, product, projection)
                val free = tiers.sumOf { it.free }
                SelectorOption(s.id, s.code, stringResource(R.string.shelf_free_summary, tiers.size, free), enabled = free >= count,
                    reason = if (free < count) stringResource(R.string.location_not_enough, free) else null)
            }, f.shelfId, { o -> vm.update { it.copy(shelfId = o.id, locationId = if (it.shelfId == o.id) it.locationId else null) }; picker = null },
                { picker = null })
        }
        "tier" -> {
            val count = f.boxCount.toIntOrNull()?.takeIf { it > 0 } ?: 1
            val allFree = vm.eligibleTiers(f.shelfId, product, projection).sumOf { it.free }
            val all = SelectorOption(ALL_TIERS, stringResource(R.string.tier_all), stringResource(R.string.tier_all_hint, allFree), enabled = allFree >= count,
                reason = if (allFree < count) stringResource(R.string.location_not_enough, allFree) else null)
            SelectorSheet(stringResource(R.string.field_tier), listOf(all) + locations.filter { it.shelfId == f.shelfId }.map { l ->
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
        onSaveDraft = { leaving = false; scope.launch { vm.persist(); nav.navigate(Routes.draftSaved(vm.localId)) { popUpTo(Routes.HOME) } } },
        onDiscard = { leaving = false; vm.discard { nav.popBackStack() } })
    if (confirming) InboundConfirmDialog(vm, product, preview, locations, projection,
        onConfirm = { confirming = false; vm.generate { nav.navigate(Routes.inboundReview(vm.localId)) } },
        onDismiss = { confirming = false })
}

/**
 * Popup xác nhận trước khi sinh chi tiết (M036): mọi thông tin đã nhập của nhóm hàng — người lập, sản phẩm, ngày nhập lô, ngày lên kệ,
 * số box, mã box đầu/cuối, vị trí nhận (chọn tầng "Tất cả": số box từng tầng), quy cách, tổng dự kiến, mã lô, lý do nhập.
 */
@Composable
private fun InboundConfirmDialog(
    vm: InboundViewModel,
    product: ProductEntity?,
    preview: GroupPreview,
    locations: List<LocationEntity>,
    projection: Projection?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val f = vm.form
    val range = preview.range as? RangeResult.Ok
    val count = range?.codes?.size ?: 0
    val placement = if (f.locationId == ALL_TIERS) {
        vm.allTiersPlan(f.shelfId, product, count, projection).orEmpty().groupingBy { it }.eachCount()
            .map { (l, n) -> "${l.shelfCode} / ${l.tierName} · ${boxText(n)}" }.joinToString("\n").ifEmpty { "—" }
    } else {
        locations.firstOrNull { it.id == f.locationId }?.let { "${it.shelfCode} / ${it.tierName}" } ?: "—"
    }
    ReceiptConfirmDialog(
        title = stringResource(R.string.inbound_confirm_title),
        message = stringResource(R.string.inbound_confirm_message),
        fields = listOf(
            stringResource(R.string.receipt_field_creator) to vm.creator,
            stringResource(R.string.field_product) to (product?.canonicalCode ?: "—"),
            stringResource(R.string.field_received_date) to Fmt.date(f.receivedDate),
            stringResource(R.string.field_shelved_date) to Fmt.date(f.shelvedDate),
            stringResource(R.string.field_box_count) to boxText(count),
            stringResource(R.string.field_first_box) to (range?.first?.value ?: "—"),
            stringResource(R.string.field_last_box) to (range?.last?.value ?: "—"),
            stringResource(R.string.inbound_field_location) to placement,
            stringResource(R.string.field_pack_size) to (f.packSize.toIntOrNull()?.let { pcsText(it) } ?: "—"),
            stringResource(R.string.inbound_preview_total) to pcsText(preview.totalPcs),
            stringResource(R.string.inbound_confirm_batch) to f.externalBatchCode.ifBlank { "—" },
            stringResource(R.string.field_reason_inbound) to vm.reason.ifBlank { "—" },
        ),
        confirmText = stringResource(R.string.inbound_confirm_generate),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** Ô "Tầng" hiển thị số tầng như mockup ("1"), lấy từ tên tầng "Tầng 1"; không tách được thì giữ tên. */
private fun LocationEntity.tierNumber(): String = Regex("\\d+").find(tierName)?.value ?: tierName

/** M036: thẻ "Kiểm tra trước khi sinh" — dải mã dự kiến, số dòng sẽ tạo, tổng dự kiến. */
@Composable
private fun PreviewCard(p: GroupPreview) {
    SanovaCard {
        Text(stringResource(R.string.inbound_preview_title), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
        Spacer(Modifier.height(Spacing.xs))
        val ok = p.range as? RangeResult.Ok
        KeyValue(stringResource(R.string.inbound_preview_range), ok?.let { "${it.first.value} → ${it.last.value}" } ?: "—")
        KeyValue(stringResource(R.string.inbound_preview_lines), ok?.let { stringResource(R.string.inbound_preview_lines_value, it.codes.size) } ?: "—")
        KeyValue(stringResource(R.string.inbound_preview_total), if (ok != null && p.totalPcs > 0) pcsText(p.totalPcs) else "—")
    }
}

/**
 * M040/M041: chỉ báo bước 2, thẻ thông tin nhóm, "Chi tiết từng box"; nhấn giữ một box để chọn (M041) rồi "Xóa dòng hàng lẻ";
 * chạm box để ghi chú (D01); "Thêm nhóm hàng", "Thêm dòng hàng lẻ"; nút "Sửa thông tin" + "Lưu phiếu nhập".
 */
@Composable
fun InboundReviewScreen(nav: NavController, vm: InboundViewModel = hiltViewModel()) {
    val lines by vm.lines.collectAsState()
    val groups by vm.groups.collectAsState()
    val products by vm.products.collectAsState()
    val locations by vm.locations.collectAsState()
    val selected = remember { mutableStateListOf<String>() }
    var noteLine by remember { mutableStateOf<ReceiptLineEntity?>(null) }
    ScreenScaffold(stringResource(R.string.inbound_review_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.inbound_save), {
            vm.complete { nav.navigate(Routes.saved(vm.localId)) { popUpTo(Routes.HOME) } }
        }, primaryEnabled = lines.isNotEmpty(), secondaryText = stringResource(R.string.common_edit_info), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = 10.dp) {
            item { StepIndicator(listOf(stringResource(R.string.step_info), stringResource(R.string.step_review)), 1) }
            if (vm.issues.isNotEmpty()) item {
                Banner(BannerKind.ERROR, stringResource(R.string.review_fix_title), vm.issues.map { "• " + issueText(it, lines) }.joinToString("\n"))
            }
            groups.filter { it.generated }.forEach { g ->
                item {
                    val gl = lines.filter { it.groupId == g.groupId }
                    val loc = locations.firstOrNull { it.id == g.locationId }
                    // Chạm thẻ nhóm để sửa thông tin nhóm đó (không thêm nút ngoài mockup).
                    SanovaCard(onClick = { vm.editGroup(g.groupId); nav.popBackStack() }, contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = 10.dp)) {
                        KeyValue(stringResource(R.string.field_product), products.firstOrNull { it.id == g.productId }?.canonicalCode ?: "—")
                        val placed = if (g.locationId == ALL_TIERS) gl.mapNotNull { l -> locations.firstOrNull { it.id == l.destLocationId } }.distinct() else emptyList()
                        KeyValue(stringResource(R.string.inbound_field_location),
                            if (placed.isNotEmpty()) "${placed.first().shelfCode} / ${placed.joinToString(", ") { it.tierName }}"
                            else loc?.let { "${it.shelfCode} / ${it.tierName}" } ?: "—")
                        KeyValue(stringResource(R.string.field_received_date), Fmt.date(g.receivedDate))
                        KeyValue(stringResource(R.string.field_shelved_date), Fmt.date(g.shelvedDate))
                        KeyValue(stringResource(R.string.inbound_field_box_count), "${gl.size}")
                        KeyValue(stringResource(R.string.receipt_field_total), pcsText(gl.sumOf { it.actualPcs }))
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.receipt_lines_title), Modifier.padding(top = Spacing.md)) }
            items(lines.size, key = { lines[it].lineId }) { i ->
                val l = lines[i]
                val selecting = selected.isNotEmpty()
                BoxRow(l.boxCode, l.productCode, l.actualPcs, l.destLocationCode?.let { code -> locations.firstOrNull { it.code == code }?.let { "${it.shelfCode} / ${it.tierName}" } ?: code },
                    note = l.note,
                    selected = if (selecting) l.lineId in selected else null,
                    onToggle = if (selecting) ({ if (l.lineId in selected) selected.remove(l.lineId) else selected.add(l.lineId) }) else null,
                    onClick = if (selecting) null else ({ noteLine = l }),
                    onLongClick = if (selecting) null else ({ selected.add(l.lineId); Unit }))
            }
            item {
                Column(Modifier.padding(top = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    if (selected.isNotEmpty()) ActionRowButton(SanovaIcons.Trash, stringResource(R.string.inbound_delete_loose)) {
                        vm.deleteLines(selected.toList()); selected.clear()
                    }
                    ActionRowButton(SanovaIcons.Plus, stringResource(R.string.inbound_add_group)) { vm.newGroup(); nav.popBackStack() }
                    ActionRowButton(SanovaIcons.Plus, stringResource(R.string.inbound_add_loose)) { nav.navigate(Routes.inboundLoose(vm.localId)) }
                }
            }
        }
    }
    noteLine?.let { l -> BoxNoteDialog(l, onSave = { note -> vm.updateLine(l.lineId, l.actualPcs, note); noteLine = null }, onDismiss = { noteLine = null }) }
}

/** Nút hành động viền (M040): icon teal + chữ Bold 14 căn trái, cao 56. */
@Composable
private fun ActionRowButton(icon: ImageVector, text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SanovaColors.Outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = SanovaColors.Surface, contentColor = SanovaColors.Primary),
        contentPadding = PaddingValues(horizontal = Spacing.lg),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(Spacing.md))
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
fun issueText(i: Issue, lines: List<ReceiptLineEntity>): String {
    val box = lines.firstOrNull { it.lineId == i.lineId }?.boxCode
    val text = errorText(i.code, i.params)
    return if (box != null && !text.contains(box)) "$box: $text" else text
}

/** M042: dòng hàng lẻ là một container riêng: Sản phẩm (chỉ đọc), PCS thực nhận (chọn), Mã box tham chiếu; nút "Thêm dòng". */
@Composable
fun InboundLooseScreen(nav: NavController, vm: InboundViewModel = hiltViewModel()) {
    var code by rememberSaveable { mutableStateOf("") }
    var pcs by rememberSaveable { mutableStateOf<Int?>(null) }
    var pickPcs by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val groups by vm.groups.collectAsState()
    val products by vm.products.collectAsState()
    val group = groups.lastOrNull { it.generated }
    val product = products.firstOrNull { it.id == group?.productId }
    val pack = group?.packSize ?: product?.defaultPackSize ?: 0
    ScreenScaffold(stringResource(R.string.inbound_loose_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.inbound_loose_add), {
            vm.addLoose(code, pcs ?: 0, "", { error = it }) { nav.popBackStack() }
        }, primaryEnabled = pcs != null && code.isNotBlank())
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item { TextInput(stringResource(R.string.field_product), product?.canonicalCode ?: "—", {}, required = true, readOnly = true) }
            item {
                SelectorField(stringResource(R.string.field_actual_pcs), pcs?.toString(), { pickPcs = true }, required = true,
                    error = error?.takeIf { it == "INVALID_QUANTITY" || it == "PCS_EXCEEDS_PACK_SIZE" }?.let { errorText(it) })
            }
            item {
                TextInput(stringResource(R.string.field_box_code_new), code, { code = it.uppercase().take(16); error = null }, required = true,
                    error = error?.takeIf { it != "INVALID_QUANTITY" && it != "PCS_EXCEEDS_PACK_SIZE" }?.let { errorText(it) })
            }
        }
    }
    if (pickPcs) SelectorSheet(stringResource(R.string.field_actual_pcs), (1..pack.coerceAtLeast(1)).map { SelectorOption("$it", "$it") },
        pcs?.toString(), { o -> pcs = o.id.toInt(); error = null; pickPcs = false }, { pickPcs = false }, searchable = false)
}

/** D01 "Ghi chú box": thẻ Mã box / Sản phẩm / Tình trạng, ô "Ghi nhận hỏng", nút "Hủy" + "Lưu ghi chú". */
@Composable
private fun BoxNoteDialog(line: ReceiptLineEntity, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var note by rememberSaveable { mutableStateOf(line.note ?: "") }
    SanovaDialog(onDismiss, stringResource(R.string.box_note_title)) {
        Spacer(Modifier.height(Spacing.lg))
        InfoCard {
            KeyValue(stringResource(R.string.manual_box_code), line.boxCode)
            KeyValue(stringResource(R.string.field_product), line.productCode)
            KeyValue(stringResource(R.string.box_note_condition), stringResource(if (line.note.isNullOrBlank()) R.string.box_note_normal else R.string.box_note_damaged))
        }
        Spacer(Modifier.height(Spacing.lg))
        TextInput(stringResource(R.string.box_note_field), note, { note = it.take(500) }, singleLine = false, minLines = 3)
        Spacer(Modifier.height(Spacing.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            SecondaryButton(stringResource(R.string.common_cancel), onDismiss, Modifier.weight(1f))
            PrimaryButton(stringResource(R.string.box_note_save), { onSave(note) }, Modifier.weight(1f))
        }
    }
}
