@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sanova.wms.feature.move

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.CompleteResult
import com.sanova.wms.core.data.repo.Issue
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BusinessCalendar
import com.sanova.wms.core.domain.Limits
import com.sanova.wms.core.domain.ProjectedBox
import com.sanova.wms.core.domain.Projection
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.feature.inbound.issueText
import com.sanova.wms.feature.scan.ScanHit
import com.sanova.wms.feature.scan.ScanPurpose
import com.sanova.wms.feature.scan.ScanResultEffect
import com.sanova.wms.ui.components.allChip
import com.sanova.wms.ui.components.filterValue
import com.sanova.wms.ui.components.FILTER_ALL
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.ConfirmBox
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.FilterField
import com.sanova.wms.ui.components.FilterIconButton
import com.sanova.wms.ui.components.FilterSheet
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.ReceiptConfirmDialog
import com.sanova.wms.ui.components.RemovableChip
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ShelfIcon
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SearchField
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.StepIndicator
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.UnsavedChangesDialog
import com.sanova.wms.ui.components.boxSpecText
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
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

    /** Bỏ vị trí nguồn đã chọn (xóa chip "Kệ …"/"Tầng …" ở M071) để chọn lại kệ nguồn. */
    fun chooseSourceNone() {
        selected.clear()
        sourceLocationId = null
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

/** "T001 / Tầng 1" như mockup. */
private fun LocationEntity.label() = "$shelfCode / $tierName"

/** Bộ lọc trên màn chọn box (D03/D04): áp dụng tại giao diện, không đổi cách chọn/kiểm tra box. */
private data class BoxFilter(
    val productId: String? = null,
    val received: String? = null,
    val shelved: String? = null,
    val shelf: String? = null,
    val tier: String? = null,
) {
    val count get() = listOfNotNull(productId, received, shelved, shelf, tier).size
}

/**
 * M051/M054 (xuất kho), M070 (chọn kệ nguồn) và M071 (chọn box điều chuyển): mốc dữ liệu, ô tìm kiếm có nút quét + nút lọc,
 * chip điều kiện, danh sách box có ô chọn, thẻ "Đang chọn"; nút "Bỏ chọn" + "Tiếp tục" / "Chọn vị trí đích".
 */
@Composable
fun BoxSelectScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    val products by vm.products.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var leaving by rememberSaveable { mutableStateOf(false) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var filter by remember { mutableStateOf(BoxFilter()) }
    ScanResultEffect(nav) { vm.onScan(it) }
    val isTransfer = r?.type == ReceiptType.TRANSFER.wire
    val back: () -> Unit = { if (vm.isEmptyDraft()) vm.discard { nav.popBackStack() } else leaving = true }
    BackHandler(onBack = back)
    val chosen = vm.selectedBoxes()
    val locs = locations.associateBy { it.id }
    val choosingSource = isTransfer && vm.sourceLocationId == null
    // Lọc + sắp xếp toàn bộ box chỉ khi dữ liệu/ô tìm/nguồn đổi, không phải ở mỗi lần chọn box.
    val candidates = remember(projection, locations, vm.query, vm.sourceLocationId, vm.filterProduct, vm.filterLocation, r?.type) { vm.candidates() }
    val boxes = candidates.filter { pb ->
        val l = locs[pb.box.locationId]
        filter.productId.filterValue().let { it == null || pb.box.productId == it } &&
            filter.received.filterValue().let { it == null || pb.box.receivedDate == it } &&
            filter.shelved.filterValue().let { it == null || pb.box.shelvedDate == it } &&
            filter.shelf.filterValue().let { it == null || l?.shelfCode == it } &&
            filter.tier.filterValue().let { it == null || l?.tierName == it }
    }
    val title = stringResource(when {
        choosingSource -> R.string.transfer_source_title
        isTransfer -> R.string.transfer_select_title
        else -> R.string.issue_select_title
    })
    val chips = buildList {
        if (isTransfer && !choosingSource) vm.sourceLocationId?.let { locs[it] }?.let { src ->
            add(stringResource(R.string.select_chip_shelf, src.shelfCode) to { vm.chooseSourceNone() })
            add(src.tierName to { vm.chooseSourceNone() })
        }
        filter.productId?.let { id ->
            add((if (id == FILTER_ALL) allChip(R.string.filter_product) else products.firstOrNull { it.id == id }?.canonicalCode ?: id) to { filter = filter.copy(productId = null) })
        }
        filter.received?.let {
            add((if (it == FILTER_ALL) allChip(R.string.field_received_date) else stringResource(R.string.box_received_on, Fmt.date(it))) to { filter = filter.copy(received = null) })
        }
        filter.shelved?.let {
            add((if (it == FILTER_ALL) allChip(R.string.field_shelved_date) else stringResource(R.string.box_shelved_on, Fmt.date(it))) to { filter = filter.copy(shelved = null) })
        }
        filter.shelf?.let { add((if (it == FILTER_ALL) allChip(R.string.field_shelf) else stringResource(R.string.select_chip_shelf, it)) to { filter = filter.copy(shelf = null) }) }
        filter.tier?.let { add((if (it == FILTER_ALL) allChip(R.string.field_tier) else it) to { filter = filter.copy(tier = null) }) }
    }
    ScreenScaffold(title, onBack = back, actions = {
        TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { nav.navigate(Routes.LOADING_DATA) }, iconSize = 28.dp)
    }, bottomBar = {
        if (!choosingSource) BottomActions(
            primaryText = stringResource(if (isTransfer) R.string.transfer_choose_destination else R.string.common_continue),
            onPrimary = { vm.persistSelection { nav.navigate(if (isTransfer) Routes.destination(vm.localId) else Routes.issueForm(vm.localId)) } },
            primaryEnabled = chosen.isNotEmpty(),
            secondaryText = if (chosen.isNotEmpty()) stringResource(R.string.common_clear_selection) else null,
            onSecondary = { vm.selected.clear() },
        )
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            item { DataStamp(cursor?.lastSuccessAt) }
            if (isTransfer && !choosingSource) item { StepIndicator(transferSteps.map { stringResource(it) }, 0) }
            item {
                Row(Modifier.padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    SearchField(vm.query, { vm.query = it.take(32) }, stringResource(R.string.select_search_placeholder), Modifier.weight(1f),
                        onScan = { nav.navigate(Routes.scan(ScanPurpose.EXISTING_BOX.name, multi = true)) })
                    Spacer(Modifier.width(Spacing.md))
                    val sourceChips = if (isTransfer && !choosingSource) 2 else 0
                    FilterIconButton(filter.count + sourceChips, { showFilter = true })
                }
            }
            if (chips.isNotEmpty()) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    chips.forEach { (label, remove) -> RemovableChip(label, onRemove = remove) }
                }
            }
            if (projection != null && projection?.boxes.isNullOrEmpty()) item {
                EmptyState(SanovaIcons.Box, stringResource(R.string.data_none), stringResource(R.string.lookup_no_cache_hint))
            }
            if (vm.skippedScan > 0) item {
                Banner(BannerKind.WARNING, pluralStringResource(R.plurals.scan_skipped, vm.skippedScan, vm.skippedScan),
                    stringResource(if (isTransfer) R.string.scan_skipped_transfer_hint else R.string.scan_skipped_hint),
                    actionText = stringResource(R.string.common_ok), onAction = { vm.skippedScan = 0 })
            }
            if (choosingSource) {
                // M070: lưới vị trí nguồn 2 cột.
                val onShelf = projection?.boxes?.values?.filter { it.onShelf && it.box.id !in (projection?.lockedBy ?: emptyMap()) } ?: emptyList()
                val byLocation = onShelf.groupBy { it.box.locationId }
                val q = vm.query.trim().uppercase()
                val sources = locations.filter { l ->
                    val atLoc = byLocation[l.id]
                    l.active && atLoc != null &&
                        filter.productId.filterValue().let { p -> p == null || atLoc.any { it.box.productId == p } } &&
                        filter.shelf.filterValue().let { it == null || l.shelfCode == it } && filter.tier.filterValue().let { it == null || l.tierName == it } &&
                        (q.isEmpty() || l.code.contains(q) || l.shelfCode.contains(q))
                }
                item { SectionTitle(stringResource(R.string.select_list_plain), Modifier.padding(top = Spacing.sm)) }
                items(sources.chunked(2).size) { i ->
                    // Mỗi quy cách một dòng (không gộp 48 và 50 PCS/box); hai thẻ cùng hàng cao bằng nhau.
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        sources.chunked(2)[i].forEach { l ->
                            val here = byLocation[l.id].orEmpty()
                            SourceCard(l.label(), boxSpecText(here.map { it.box.onShelfPcs }), Modifier.weight(1f).fillMaxHeight()) { vm.chooseSource(l.id) }
                        }
                        if (sources.chunked(2)[i].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                item {
                    Row(Modifier.padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.select_list_title_plain), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        if (chosen.isNotEmpty()) {
                            Spacer(Modifier.width(Spacing.md))
                            Text(stringResource(R.string.select_selected_count, chosen.size), style = MaterialTheme.typography.bodySmall, color = SanovaColors.Outline)
                        }
                    }
                }
                // Ô chọn chỉ hiện sau khi nhấn giữ một box (hoặc khi đã có box được chọn, ví dụ từ quét QR);
                // lúc đang chọn, chạm để chọn/bỏ chọn; bỏ chọn hết thì danh sách trở lại dạng thường.
                val selecting = vm.selected.isNotEmpty()
                items(boxes.size, key = { boxes[it].box.id }) { i ->
                    val pb = boxes[i]
                    BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs, locs[pb.box.locationId]?.label(), receivedDate = pb.box.receivedDate,
                        shelvedDate = pb.box.shelvedDate,
                        note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) },
                        selected = if (selecting) pb.box.id in vm.selected else null,
                        onToggle = if (selecting) ({ vm.toggle(pb.box.id) }) else null,
                        onLongClick = if (selecting) null else ({ vm.toggle(pb.box.id) }))
                }
                if (chosen.isNotEmpty()) item {
                    InfoCard(Modifier.padding(top = Spacing.lg)) {
                        KeyValue(stringResource(R.string.select_count), stringResource(R.string.select_count_value, chosen.size))
                        KeyValue(stringResource(R.string.select_total), pcsText(chosen.sumOf { it.box.onShelfPcs }))
                    }
                }
            }
        }
    }
    if (showFilter) {
        val pool = projection?.boxes?.values?.filter { it.onShelf } ?: emptyList()
        val withDates = if (choosingSource) emptyList() else listOf(
            FilterField("received", SanovaIcons.Calendar, stringResource(R.string.field_received_date),
                pool.map { it.box.receivedDate }.distinct().sortedDescending().map { SelectorOption(it, Fmt.date(it)) }),
            FilterField("shelved", SanovaIcons.Calendar, stringResource(R.string.field_shelved_date),
                pool.mapNotNull { it.box.shelvedDate }.distinct().sortedDescending().map { SelectorOption(it, Fmt.date(it)) }),
        )
        val withLocation = if (isTransfer && !choosingSource) emptyList() else listOf(
            FilterField("shelf", SanovaIcons.Box, stringResource(R.string.field_shelf), image = R.drawable.ic_shelf, options =
                locations.map { it.shelfCode }.distinct().sorted().map { SelectorOption(it, it) }, fieldWidth = 125.dp),
            FilterField("tier", SanovaIcons.History, stringResource(R.string.field_tier),
                locations.map { it.tierName }.distinct().sorted().map { SelectorOption(it, it) }, fieldWidth = 90.dp),
        )
        FilterSheet(
            title = stringResource(R.string.filter_title),
            fields = listOf(FilterField("product", SanovaIcons.Box, stringResource(R.string.filter_product),
                products.filter { it.active }.map { SelectorOption(it.id, it.canonicalCode) })) + withDates + withLocation,
            values = mapOf("product" to filter.productId, "received" to filter.received, "shelved" to filter.shelved, "shelf" to filter.shelf, "tier" to filter.tier),
            onApply = { v -> filter = BoxFilter(v["product"], v["received"], v["shelved"], v["shelf"], v["tier"]); showFilter = false },
            onDismiss = { showFilter = false },
        )
    }
    if (leaving) UnsavedChangesDialog(onKeepEditing = { leaving = false },
        onSaveDraft = { leaving = false; vm.persistSelection { vm.flush { nav.navigate(Routes.draftSaved(vm.localId)) { popUpTo(Routes.HOME) } } } },
        onDiscard = { leaving = false; vm.discard { nav.popBackStack() } })
}

/** Thẻ vị trí nguồn (M070): icon kệ 24 + "T001 / Tầng 1" Bold 12 + số box R12 #637580. */
@Composable
private fun SourceCard(title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    SanovaCard(modifier.heightIn(min = 66.dp), onClick = onClick, contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShelfIcon(size = 28.dp)
            Spacer(Modifier.width(Spacing.md))
            Column {
                Text(title, style = MaterialTheme.typography.labelMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(Spacing.xs))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SanovaColors.Outline)
            }
        }
    }
}

/** Ô lý do dạng chọn (M055 "Lý do giao"): vẫn gõ tự do được; mũi tên mở danh sách lý do thường dùng. */
@Composable
private fun ReasonField(label: String, vm: MoveViewModel, submitted: Boolean, suggestions: List<Int>) {
    var open by rememberSaveable { mutableStateOf(false) }
    val options = suggestions.map { stringResource(it) }
    TextInput(label, vm.reason, { vm.onReason(it) }, required = true,
        error = if (submitted && vm.reason.isBlank()) stringResource(R.string.err_reason_required) else null,
        trailingPadding = 0.dp,
        trailing = {
            IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
                Icon(SanovaIcons.ChevronDown, contentDescription = stringResource(R.string.common_select_label, label), tint = SanovaColors.OnSurface)
            }
        })
    if (open) SelectorSheet(label, options.map { SelectorOption(it, it) }, options.firstOrNull { it == vm.reason },
        { o -> vm.onReason(o.id); open = false }, { open = false }, searchable = false)
}

/** M055: Người lập, Bộ phận nhận, Ngày giao, Lý do giao; thẻ Nguồn hàng / Đã chọn; danh sách box; "Lưu nháp" + "Đối chiếu". */
@Composable
fun IssueFormScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    var picker by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val back: () -> Unit = { vm.flush { nav.popBackStack() } }
    BackHandler(onBack = back)
    val receipt = r ?: return
    ScreenScaffold(stringResource(R.string.uc_issue), onBack = back, bottomBar = {
        BottomActions(stringResource(R.string.common_review), {
            submitted = true
            if (receipt.departmentId != null && vm.reason.isNotBlank()) vm.flush { nav.navigate(Routes.moveReview(vm.localId)) }
        }, secondaryText = stringResource(R.string.common_save_draft), onSecondary = {
            vm.flush { nav.navigate(Routes.draftSaved(vm.localId)) { popUpTo(Routes.HOME) } }
        })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                Text(stringResource(R.string.receipt_creator_readonly, vm.creator), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
            }
            item {
                SelectorField(stringResource(R.string.field_department_receive), departments.firstOrNull { it.id == receipt.departmentId }?.name,
                    { picker = true }, required = true,
                    error = if (submitted && receipt.departmentId == null) stringResource(R.string.err_department_required) else null)
            }
            item { DateInput(stringResource(R.string.field_issue_date), LocalDate.parse(receipt.businessDate), { vm.setDate(it) }, required = true, maxDate = vm.today) }
            item { ReasonField(stringResource(R.string.field_reason_issue), vm, submitted, listOf(R.string.reason_issue_packing, R.string.reason_issue_loose)) }
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.issue_sources), lines.mapNotNull { l -> locations.firstOrNull { it.id == l.sourceLocationId }?.label() ?: l.sourceLocationCode }
                        .distinct().joinToString(", ").ifEmpty { "—" })
                    KeyValue(stringResource(R.string.issue_selected), "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}")
                }
            }
            items(lines.size, key = { lines[it].lineId }) { i -> MoveLineRow(lines[i], locations, projection) }
        }
    }
    if (picker) SelectorSheet(stringResource(R.string.field_department_receive), departments.map { SelectorOption(it.id, it.name, it.code) },
        receipt.departmentId, { o -> vm.setDepartment(o.id); picker = false }, { picker = false })
}

/** Dòng box trong phiếu xuất/điều chuyển: vị trí nguồn "T001 / Tầng 1", ngày nhập lô và lên kệ (theo dữ liệu box trên máy). */
@Composable
private fun MoveLineRow(l: ReceiptLineEntity, locations: List<LocationEntity>, projection: Projection?) {
    val box = l.boxId?.let { projection?.boxes?.get(it)?.box }
    BoxRow(l.boxCode, l.productCode, l.actualPcs, locations.firstOrNull { it.id == l.sourceLocationId }?.label() ?: l.sourceLocationCode,
        receivedDate = l.receivedDate, shelvedDate = box?.shelvedDate,
        note = l.afterOperationId?.let { stringResource(R.string.projected_dependency) })
}

/** M075: chỉ báo bước 2; thẻ nguồn; danh sách vị trí đích (chọn: nền mint + dấu tích; không chọn được: nền xám). */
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
    val destLabel = locations.firstOrNull { it.id == dest }?.label()
    ScreenScaffold(stringResource(R.string.transfer_destination_title), onBack = back, actions = {
        TopBarIcon(SanovaIcons.QrScan, stringResource(R.string.transfer_scan_destination), onClick = { nav.navigate(Routes.scan(ScanPurpose.LOCATION.name)) })
    }, bottomBar = {
        BottomActions(
            if (destLabel != null) stringResource(R.string.transfer_use_destination, destLabel) else stringResource(R.string.transfer_choose_destination),
            {
                submitted = true
                if (dest != null && vm.reason.isNotBlank()) vm.flush { nav.navigate(Routes.moveReview(vm.localId)) }
            }, primaryEnabled = dest != null,
        )
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item { StepIndicator(transferSteps.map { stringResource(it) }, 1) }
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.field_source_location), locations.firstOrNull { it.id == source }?.label() ?: lines.firstOrNull()?.sourceLocationCode ?: "—")
                    KeyValue(stringResource(R.string.transfer_moving), "${boxText(need)} · ${pcsText(lines.sumOf { it.actualPcs })}")
                }
            }
            // Lý do điều chuyển là trường bắt buộc của phiếu (mockup không vẽ) nên vẫn giữ ở bước này.
            item { ReasonField(stringResource(R.string.field_reason_transfer), vm, submitted, listOf(R.string.reason_transfer_reorganize, R.string.reason_transfer_free_space)) }
            val options = locations.filter { it.active || it.id == source }.sortedBy { it.code }
            items(options.size, key = { options[it].id }) { i ->
                val l = options[i]
                val free = projection?.free(l) ?: (l.capacitySlots - l.occupiedSlots)
                val allowed = l.allowedProductIds.isBlank() || productIds.all { it in l.allowedProductIds.split(',') }
                val disabled = when {
                    l.id == source -> stringResource(R.string.transfer_same_as_source)
                    !l.active -> stringResource(R.string.location_inactive)
                    !allowed -> stringResource(R.string.location_product_not_allowed)
                    free < need -> stringResource(R.string.transfer_free_not_enough, free)
                    else -> null
                }
                DestinationCard(l.label(), disabled ?: stringResource(R.string.transfer_free, free), selected = l.id == dest, enabled = disabled == null) {
                    vm.setDestination(l)
                }
            }
        }
    }
}

@Composable
private fun DestinationCard(title: String, subtitle: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    SanovaCard(
        Modifier.heightIn(min = 88.dp),
        onClick = if (enabled) onClick else null,
        selected = selected,
        containerColor = when {
            selected -> SanovaColors.PrimaryContainer
            enabled -> SanovaColors.Surface
            else -> SanovaColors.NeutralContainer
        },
        contentPadding = PaddingValues(Spacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(Spacing.sm))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = if (enabled) SanovaColors.Primary else SanovaColors.Outline)
            }
            if (selected) Icon(SanovaIcons.CheckCircle, contentDescription = stringResource(R.string.common_selected), tint = SanovaColors.Primary,
                modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * M056 (đối chiếu xuất): thẻ thông tin + "Box giao cho bộ phận"; M076 (đối chiếu điều chuyển): chỉ báo bước 3, thẻ Nguồn và Đích
 * ("Hiện tại → Dự kiến") nối bằng icon hai mũi tên; danh sách box.
 */
@Composable
fun MoveReviewScreen(nav: NavController, vm: MoveViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    var saving by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val receipt = r ?: return
    val isTransfer = receipt.type == ReceiptType.TRANSFER.wire
    ScreenScaffold(stringResource(if (isTransfer) R.string.transfer_review_title else R.string.issue_review_title), onBack = { nav.popBackStack() }, bottomBar = {
        // Lưu phiếu chỉ sau khi nhân viên xem lại toàn bộ thông tin trong popup và bấm "Xác nhận lưu".
        BottomActions(stringResource(if (isTransfer) R.string.transfer_save else R.string.issue_save), { confirming = true }, loading = saving,
            secondaryText = stringResource(if (isTransfer) R.string.transfer_change_destination else R.string.issue_edit_selection),
            onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            if (isTransfer) item { StepIndicator(transferSteps.map { stringResource(it) }, 2) }
            if (vm.issues.isNotEmpty()) item {
                Banner(BannerKind.ERROR, stringResource(R.string.review_fix_title), vm.issues.map { "• " + issueText(it, lines) }.joinToString("\n"))
            }
            if (isTransfer) {
                val src = locations.firstOrNull { it.id == lines.firstOrNull()?.sourceLocationId }
                val dst = locations.firstOrNull { it.id == lines.firstOrNull()?.destLocationId }
                item {
                    SanovaCard(Modifier.padding(top = Spacing.lg)) {
                        Text(stringResource(R.string.transfer_source), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        if (src != null) {
                            val now = projection?.occupancy?.get(src.id) ?: src.occupiedSlots
                            KeyValue(stringResource(R.string.field_source_location), src.label())
                            KeyValue(stringResource(R.string.transfer_current_to_projected), stringResource(R.string.transfer_box_change, now, now - lines.size))
                        }
                    }
                }
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Icon(SanovaIcons.Transfer, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
                    }
                }
                item {
                    SanovaCard {
                        Text(stringResource(R.string.transfer_destination), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        if (dst != null) {
                            val now = projection?.occupancy?.get(dst.id) ?: dst.occupiedSlots
                            KeyValue(stringResource(R.string.field_destination_location), dst.label())
                            KeyValue(stringResource(R.string.transfer_current_to_projected), stringResource(R.string.transfer_box_change, now, now + lines.size))
                        }
                    }
                }
                item { Spacer(Modifier.height(Spacing.xs)) }
            } else {
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.field_department_receive), departments.firstOrNull { it.id == receipt.departmentId }?.name ?: "—")
                        KeyValue(stringResource(R.string.receipt_field_creator), vm.creator)
                        KeyValue(stringResource(R.string.field_issue_date), Fmt.date(receipt.businessDate))
                        KeyValue(stringResource(R.string.field_source_location), lines.mapNotNull { l -> locations.firstOrNull { it.id == l.sourceLocationId }?.label() ?: l.sourceLocationCode }
                            .distinct().joinToString(", ").ifEmpty { "—" })
                        KeyValue(stringResource(R.string.receipt_field_total), pcsText(lines.sumOf { it.actualPcs }))
                    }
                }
                item { SectionTitle(stringResource(R.string.issue_lines_title), Modifier.padding(top = Spacing.md)) }
            }
            items(lines.size, key = { lines[it].lineId }) { i -> MoveLineRow(lines[i], locations, projection) }
        }
    }
    if (confirming) MoveConfirmDialog(receipt, lines, isTransfer, vm.creator, vm.reason, departments.firstOrNull { it.id == receipt.departmentId }?.name,
        locations, projection,
        onConfirm = {
            confirming = false
            saving = true
            vm.complete { nav.navigate(Routes.saved(vm.localId)) { popUpTo(Routes.HOME) } }.invokeOnCompletion { saving = false }
        },
        onDismiss = { confirming = false })
}

/**
 * Popup xác nhận trước khi lưu phiếu xuất (Bộ phận nhận, Người lập, Ngày giao, Lý do giao, Vị trí nguồn, Tổng lượng) hoặc phiếu
 * điều chuyển (Người lập, Ngày, Lý do, Nguồn và Đích kèm số box hiện tại → dự kiến, Tổng lượng), cùng danh sách từng box.
 */
@Composable
private fun MoveConfirmDialog(
    receipt: ReceiptEntity,
    lines: List<ReceiptLineEntity>,
    isTransfer: Boolean,
    creator: String,
    reason: String,
    departmentName: String?,
    locations: List<LocationEntity>,
    projection: Projection?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val locs = locations.associateBy { it.id }
    val total = "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}"
    val sources = lines.mapNotNull { l -> locs[l.sourceLocationId]?.label() ?: l.sourceLocationCode }.distinct().joinToString(", ").ifEmpty { "—" }
    val fields = if (isTransfer) {
        val src = locs[lines.firstOrNull()?.sourceLocationId]
        val dst = locs[lines.firstOrNull()?.destLocationId]
        val srcText = src?.let { l ->
            val now = projection?.occupancy?.get(l.id) ?: l.occupiedSlots
            l.label() + "\n" + stringResource(R.string.transfer_box_change, now, now - lines.size)
        } ?: sources
        val dstText = dst?.let { l ->
            val now = projection?.occupancy?.get(l.id) ?: l.occupiedSlots
            l.label() + "\n" + stringResource(R.string.transfer_box_change, now, now + lines.size)
        } ?: lines.firstOrNull()?.destLocationCode ?: "—"
        listOf(
            stringResource(R.string.receipt_field_creator) to creator,
            stringResource(R.string.field_transfer_date) to Fmt.date(receipt.businessDate),
            stringResource(R.string.field_reason_transfer) to reason.ifBlank { "—" },
            stringResource(R.string.field_source_location) to srcText,
            stringResource(R.string.field_destination_location) to dstText,
            stringResource(R.string.receipt_field_total) to total,
        )
    } else {
        listOf(
            stringResource(R.string.field_department_receive) to (departmentName ?: "—"),
            stringResource(R.string.receipt_field_creator) to creator,
            stringResource(R.string.field_issue_date) to Fmt.date(receipt.businessDate),
            stringResource(R.string.field_reason_issue) to reason.ifBlank { "—" },
            stringResource(R.string.field_source_location) to sources,
            stringResource(R.string.receipt_field_total) to total,
        )
    }
    ReceiptConfirmDialog(
        title = stringResource(if (isTransfer) R.string.transfer_confirm_title else R.string.issue_confirm_title),
        message = stringResource(if (isTransfer) R.string.transfer_confirm_message else R.string.issue_confirm_message),
        fields = fields,
        confirmText = stringResource(R.string.confirm_save),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        boxes = lines.map { ConfirmBox(it.boxCode, it.productCode, locs[it.sourceLocationId]?.label() ?: it.sourceLocationCode, it.actualPcs) },
    )
}
