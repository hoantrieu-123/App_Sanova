@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.lookup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.sanova.wms.core.data.db.ProductEntity
import com.sanova.wms.core.data.net.BoxDetailDto
import com.sanova.wms.core.data.repo.Cached
import com.sanova.wms.core.data.repo.CatalogRefresher
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.OnlineRepository
import com.sanova.wms.core.data.repo.parseInstant
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BoxStates
import com.sanova.wms.core.domain.ProjectedBox
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.feature.scan.ScanPurpose
import com.sanova.wms.feature.scan.ScanResultEffect
import com.sanova.wms.ui.components.allChip
import com.sanova.wms.ui.components.filterValue
import com.sanova.wms.ui.components.FILTER_ALL
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.FilterField
import com.sanova.wms.ui.components.FilterIconButton
import com.sanova.wms.ui.components.FilterSheet
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NoResults
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.Pill
import com.sanova.wms.ui.components.RemovableChip
import com.sanova.wms.ui.components.ResultBanner
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScentBoxIcon
import com.sanova.wms.ui.components.ShelfIcon
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SearchField
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Tra cứu đọc từ cache Room (đã xác nhận) + phiếu chờ trên máy (dự kiến, ghi rõ). Không có cache → "Chưa có dữ liệu", không hiện 0.
 */
@HiltViewModel
class LookupViewModel @Inject constructor(
    savedState: SavedStateHandle,
    catalog: CatalogRepository,
    refresher: CatalogRefresher,
    private val online: OnlineRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val wid = active?.warehouse?.warehouseId ?: ""
    val isTeamLeader = active?.isTeamLeader == true
    val isOnline = connectivity.online
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val shelves = catalog.shelves(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Kết quả lần "Tải dữ liệu" gần nhất (M106: chưa tải được dữ liệu mới). */
    val refreshState = refresher.state
    val projection = catalog.projection(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val locationId: String? = savedState["locationId"]
    val productId: String? = savedState["productId"]
    val boxId: String? = savedState["boxId"]
    var query by mutableStateOf("")
    var detail by mutableStateOf<Cached<BoxDetailDto>?>(null)
        private set
    var loadingDetail by mutableStateOf(false)
        private set

    fun onShelfBoxes(): List<ProjectedBox> = projection.value?.boxes?.values?.filter { it.onShelf } ?: emptyList()

    fun searchBoxes(): List<ProjectedBox> {
        val q = query.trim().uppercase()
        if (q.isEmpty()) return emptyList()
        return projection.value?.boxes?.values?.filter { it.box.boxCode.contains(q) }?.sortedBy { it.box.boxCode }?.take(50) ?: emptyList()
    }

    fun searchLocations(): List<LocationEntity> {
        val q = query.trim().uppercase()
        return if (q.isEmpty()) emptyList() else locations.value.filter { it.code.uppercase().contains(q) }.take(30)
    }

    fun searchProducts(): List<ProductEntity> {
        val q = query.trim().uppercase()
        return if (q.isEmpty()) emptyList() else products.value.filter { p ->
            p.canonicalCode.uppercase().contains(q) || p.name.uppercase().contains(q) || p.boxPrefix == q || p.aliases.uppercase().contains(q)
        }
    }

    fun boxIdForCode(code: String): String? = projection.value?.byCode(code)?.box?.id

    fun loadDetail() {
        val id = boxId ?: return
        viewModelScope.launch {
            loadingDetail = true
            detail = online.boxDetail(id)
            loadingDetail = false
        }
    }
}

/** "T001 / Tầng 1" như mockup. */
private fun LocationEntity.label() = "$shelfCode / $tierName"

/** Bộ lọc tra cứu (D05/D08). */
private data class LookupFilter(
    val productId: String? = null,
    val received: String? = null,
    val shelved: String? = null,
    val state: String? = null,
    val shelf: String? = null,
    val tier: String? = null,
) {
    val count get() = listOfNotNull(productId, received, shelved, state, shelf, tier).size
    val byLocation get() = (shelf != null || tier != null) && productId == null && received == null && shelved == null && state == null
}

/**
 * M097 (lưới sản phẩm), M098 (danh sách box khi lọc/tìm), M101 (lưới vị trí khi lọc kệ/tầng), M105 (chưa có dữ liệu trên máy),
 * M106 (chưa tải được dữ liệu mới). Tìm kiếm + quét + bộ lọc D08.
 */
@Composable
fun LookupScreen(nav: NavController, showBack: Boolean, vm: LookupViewModel = hiltViewModel()) {
    val projection by vm.projection.collectAsState()
    val products by vm.products.collectAsState()
    val locations by vm.locations.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val online by vm.isOnline.collectAsState()
    val refresh by vm.refreshState.collectAsState()
    var notFound by remember { mutableStateOf<String?>(null) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var filter by remember { mutableStateOf(LookupFilter()) }
    // Gom một lần cho mỗi bản projection; các ô lưới và danh sách chỉ tra map (không lọc lại toàn bộ box ở từng ô khi cuộn).
    val onShelfAll = remember(projection) { projection?.boxes?.values?.filter { it.onShelf } ?: emptyList() }
    val shelfByProduct = remember(onShelfAll) { onShelfAll.groupBy { it.box.productId } }
    val shelfByLocation = remember(onShelfAll) { onShelfAll.groupBy { it.box.locationId } }
    val productById = remember(products) { products.associateBy { it.id } }
    ScanResultEffect(nav) { hits ->
        val code = hits.firstOrNull()?.code ?: return@ScanResultEffect
        val id = vm.boxIdForCode(code)
        if (id != null) nav.navigate(Routes.box(id)) else { vm.query = code; notFound = code }
    }
    val noData = projection == null || cursor == null
    val failed = refresh is CatalogRefresher.State.Failed
    val locs = locations.associateBy { it.id }
    val chips = buildList {
        filter.productId?.let { id ->
            add((if (id == FILTER_ALL) allChip(R.string.filter_product) else products.firstOrNull { it.id == id }?.canonicalCode ?: id) to { filter = filter.copy(productId = null) })
        }
        filter.received?.let {
            add((if (it == FILTER_ALL) allChip(R.string.field_received_date) else stringResource(R.string.box_received_on, Fmt.date(it))) to { filter = filter.copy(received = null) })
        }
        filter.shelved?.let {
            add((if (it == FILTER_ALL) allChip(R.string.field_shelved_date) else stringResource(R.string.box_shelved_on, Fmt.date(it))) to { filter = filter.copy(shelved = null) })
        }
        filter.state?.let {
            add((if (it == FILTER_ALL) allChip(R.string.lookup_filter_state)
                else stringResource(if (it == "ON_SHELF") R.string.box_state_on_shelf else R.string.box_state_issued)) to { filter = filter.copy(state = null) })
        }
        filter.shelf?.let { add((if (it == FILTER_ALL) allChip(R.string.field_shelf) else stringResource(R.string.select_chip_shelf, it)) to { filter = filter.copy(shelf = null) }) }
        filter.tier?.let { add((if (it == FILTER_ALL) allChip(R.string.field_tier) else it) to { filter = filter.copy(tier = null) }) }
    }
    ScreenScaffold(stringResource(R.string.lookup_title), onBack = if (showBack) ({ nav.popBackStack() }) else null, actions = {
        TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { nav.navigate(Routes.LOADING_DATA) }, iconSize = 28.dp)
    }, bottomBar = {
        when {
            noData -> BottomActions(stringResource(R.string.lookup_download_when_online), onPrimary = { nav.navigate(Routes.LOADING_DATA) }, primaryEnabled = online)
            failed -> BottomActions(stringResource(R.string.lookup_reload), onPrimary = { nav.navigate(Routes.LOADING_DATA) })
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            item { DataStamp(cursor?.lastSuccessAt) }
            if (failed && !noData) item {
                Banner(BannerKind.INFO, stringResource(R.string.refresh_failed), stringResource(R.string.lookup_showing_saved, Fmt.dateTime(cursor?.lastSuccessAt)),
                    Modifier.padding(top = Spacing.sm))
            }
            item {
                Row(Modifier.padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    SearchField(vm.query, { vm.query = it.take(32); notFound = null }, stringResource(R.string.select_search_placeholder), Modifier.weight(1f),
                        onScan = { nav.navigate(Routes.scan(ScanPurpose.LOOKUP_BOX.name)) })
                    Spacer(Modifier.width(Spacing.md))
                    FilterIconButton(filter.count, { showFilter = true })
                }
            }
            if (chips.isNotEmpty()) item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    chips.forEach { (label, remove) -> RemovableChip(label, onRemove = remove) }
                }
            }
            notFound?.let { code -> item { ResultBanner(SanovaIcons.Search, stringResource(R.string.lookup_box_not_in_cache, code),
                listOf(stringResource(R.string.scan_not_in_cache_hint)), success = false) } }
            if (noData) {
                if (!online) item {
                    Banner(BannerKind.WARNING, stringResource(R.string.saved_offline_title), stringResource(R.string.lookup_no_data_offline), Modifier.padding(top = Spacing.sm))
                }
                item { NoResults(stringResource(R.string.lookup_no_data_title), stringResource(R.string.lookup_no_data_message)) }
                return@PageColumn
            }
            val q = vm.query.trim().uppercase()
            if (q.isEmpty() && filter.count == 0) {
                // M097: lưới sản phẩm.
                item { SectionTitle(stringResource(R.string.select_list_title_plain), Modifier.padding(top = Spacing.sm)) }
                val rows = products.filter { it.active }.chunked(2)
                items(rows.size) { i ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        rows[i].forEach { p ->
                            val boxes = shelfByProduct[p.id].orEmpty()
                            ProductTile(p.canonicalCode, boxes.size, boxes.sumOf { it.box.onShelfPcs }, Modifier.weight(1f)) { nav.navigate(Routes.product(p.id)) }
                        }
                        if (rows[i].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else if (q.isEmpty() && filter.byLocation) {
                // M101: lưới vị trí theo kệ/tầng.
                item { SectionTitle(stringResource(R.string.select_list_plain), Modifier.padding(top = Spacing.sm)) }
                // Kệ/Tầng = "Tất cả" → mọi vị trí của mọi kệ.
                val shelfSel = filter.shelf.filterValue()
                val tierSel = filter.tier.filterValue()
                val list = locations.filter { (shelfSel == null || it.shelfCode == shelfSel) && (tierSel == null || it.tierName == tierSel) }
                val rows = list.chunked(2)
                items(rows.size) { i ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        rows[i].forEach { l ->
                            val here = shelfByLocation[l.id].orEmpty()
                            val pcs = here.map { it.box.onShelfPcs }.distinct()
                            LocationTile(l.label(), if (pcs.size == 1) stringResource(R.string.select_source_uniform, here.size, pcs.first())
                                else "${boxText(here.size)} · ${pcsText(here.sumOf { it.box.onShelfPcs })}", Modifier.weight(1f)) { nav.navigate(Routes.location(l.id)) }
                        }
                        if (rows[i].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                // M098: danh sách box theo tìm kiếm/bộ lọc.
                val all = projection?.boxes?.values ?: emptyList()
                val boxes = all.filter { pb ->
                    val l = locs[pb.box.locationId]
                    val p = productById[pb.box.productId]
                    // Trạng thái: trống = đang trên kệ (mặc định); "Tất cả" = cả box trên kệ lẫn đã xuất.
                    (when (val st = filter.state) { null -> pb.onShelf; FILTER_ALL -> true; else -> (st == "ON_SHELF") == pb.onShelf }) &&
                        filter.productId.filterValue().let { it == null || pb.box.productId == it } &&
                        filter.received.filterValue().let { it == null || pb.box.receivedDate == it } &&
                        filter.shelved.filterValue().let { it == null || pb.box.shelvedDate == it } &&
                        filter.shelf.filterValue().let { it == null || l?.shelfCode == it } &&
                        filter.tier.filterValue().let { it == null || l?.tierName == it } &&
                        (q.isEmpty() || pb.box.boxCode.contains(q) || pb.box.productCode.contains(q) || (p?.name?.uppercase()?.contains(q) == true) ||
                            (l?.code?.uppercase()?.contains(q) == true) || (l?.shelfCode?.uppercase()?.contains(q) == true))
                }.sortedBy { it.box.boxCode }
                item { SectionTitle(stringResource(R.string.select_list_title_plain), Modifier.padding(top = Spacing.sm)) }
                if (boxes.isEmpty()) item { NoResults(stringResource(R.string.lookup_no_result), stringResource(R.string.lookup_no_result_hint)) }
                items(boxes.size, key = { boxes[it].box.id }) { i ->
                    val pb = boxes[i]
                    BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs,
                        if (pb.onShelf) locs[pb.box.locationId]?.label() else stringResource(R.string.box_state_issued),
                        receivedDate = pb.box.receivedDate, shelvedDate = pb.box.shelvedDate,
                        note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) },
                        onClick = { nav.navigate(Routes.box(pb.box.id)) })
                }
            }
        }
    }
    if (showFilter) {
        val pool = projection?.boxes?.values ?: emptyList()
        FilterSheet(
            title = stringResource(R.string.filter_title),
            fields = listOf(
                FilterField("product", SanovaIcons.Box, stringResource(R.string.filter_product), products.filter { it.active }.map { SelectorOption(it.id, it.canonicalCode) }),
                FilterField("received", SanovaIcons.Calendar, stringResource(R.string.field_received_date),
                    pool.map { it.box.receivedDate }.distinct().sortedDescending().map { SelectorOption(it, Fmt.date(it)) }),
                FilterField("shelved", SanovaIcons.Calendar, stringResource(R.string.field_shelved_date),
                    pool.mapNotNull { it.box.shelvedDate }.distinct().sortedDescending().map { SelectorOption(it, Fmt.date(it)) }),
                FilterField("state", SanovaIcons.Box, stringResource(R.string.lookup_filter_state), listOf(
                    SelectorOption("ON_SHELF", stringResource(R.string.box_state_on_shelf)), SelectorOption("ISSUED", stringResource(R.string.box_state_issued))),
                    fieldWidth = 132.dp),
                FilterField("shelf", SanovaIcons.Box, stringResource(R.string.field_shelf), locations.map { it.shelfCode }.distinct().sorted().map { SelectorOption(it, it) },
                    image = R.drawable.ic_shelf,
                    fieldWidth = 113.dp),
                FilterField("tier", SanovaIcons.History, stringResource(R.string.field_tier), locations.map { it.tierName }.distinct().sorted().map { SelectorOption(it, it) },
                    fieldWidth = 90.dp),
            ),
            values = mapOf("product" to filter.productId, "received" to filter.received, "shelved" to filter.shelved, "state" to filter.state,
                "shelf" to filter.shelf, "tier" to filter.tier),
            onApply = { v -> filter = LookupFilter(v["product"], v["received"], v["shelved"], v["state"], v["shelf"], v["tier"]); showFilter = false },
            onDismiss = { showFilter = false },
        )
    }
}

/** Ô sản phẩm (M097): icon thùng theo mùi + mã Bold 14; dưới cùng "23 Box" "240 PCS" Bold 12 căn phải. */
@Composable
private fun ProductTile(code: String, boxes: Int, pcs: Int, modifier: Modifier, onClick: () -> Unit) {
    SanovaCard(modifier.heightIn(min = 84.dp), onClick = onClick, contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, top = Spacing.md, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            ScentBoxIcon(code, size = 36.dp)
            Spacer(Modifier.width(Spacing.sm))
            Text(code, style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface, modifier = Modifier.padding(top = Spacing.xs))
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(stringResource(R.string.lookup_tile_boxes, boxes), style = MaterialTheme.typography.labelMedium, color = SanovaColors.OnSurface)
            Spacer(Modifier.width(Spacing.xl))
            Text(pcsText(pcs), style = MaterialTheme.typography.labelMedium, color = SanovaColors.OnSurface)
        }
    }
}

/** Ô vị trí (M101): icon kệ + "T001 / Tầng 1" Bold 12 + số box R12 #637580. */
@Composable
private fun LocationTile(title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    SanovaCard(modifier.heightIn(min = 60.dp), onClick = onClick, contentPadding = PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShelfIcon(size = 28.dp)
            Spacer(Modifier.width(Spacing.md))
            Column {
                Text(title, style = MaterialTheme.typography.labelMedium, color = SanovaColors.OnSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SanovaColors.Outline)
            }
        }
    }
}

/** M102: mốc dữ liệu, thẻ Tổng số box / Tồn đã cập nhật / Vị trí, "Hiển thị n trong n box trên kệ.", danh sách box. */
@Composable
fun LocationDetailScreen(nav: NavController, vm: LookupViewModel = hiltViewModel()) {
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val l = locations.firstOrNull { it.id == vm.locationId }
    ScreenScaffold(l?.label() ?: stringResource(R.string.lookup_location), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            if (l == null) {
                item { NoResults(stringResource(R.string.lookup_no_data_title), stringResource(R.string.lookup_no_data_message)) }
                return@PageColumn
            }
            item { DataStamp(cursor?.lastSuccessAt) }
            val boxes = projection?.boxes?.values?.filter { it.onShelf && it.box.locationId == l.id }?.sortedBy { it.box.boxCode } ?: emptyList()
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.lookup_total_boxes), boxText(boxes.size))
                    KeyValue(stringResource(R.string.lookup_stock_updated), pcsText(boxes.sumOf { it.box.onShelfPcs }))
                    KeyValue(stringResource(R.string.field_location), l.label())
                }
            }
            item { Text(stringResource(R.string.lookup_showing_n_of, boxes.size, boxes.size), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant) }
            items(boxes.size, key = { boxes[it].box.id }) { i ->
                val pb = boxes[i]
                BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs, l.label(), receivedDate = pb.box.receivedDate, shelvedDate = pb.box.shelvedDate,
                    note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) }, onClick = { nav.navigate(Routes.box(pb.box.id)) })
            }
        }
    }
}

/** M103: mốc dữ liệu, thẻ Tổng số box / Tồn trên kệ, "Hiển thị n trong n box trên kệ.", danh sách box. */
@Composable
fun ProductDetailScreen(nav: NavController, vm: LookupViewModel = hiltViewModel()) {
    val products by vm.products.collectAsState()
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val p = products.firstOrNull { it.id == vm.productId }
    ScreenScaffold(p?.canonicalCode ?: stringResource(R.string.field_product), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            if (p == null) {
                item { NoResults(stringResource(R.string.lookup_no_data_title), stringResource(R.string.lookup_no_data_message)) }
                return@PageColumn
            }
            item { DataStamp(cursor?.lastSuccessAt) }
            val boxes = projection?.boxes?.values?.filter { it.onShelf && it.box.productId == p.id }?.sortedBy { it.box.boxCode } ?: emptyList()
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.lookup_total_boxes), boxText(boxes.size))
                    KeyValue(stringResource(R.string.product_on_shelf), pcsText(boxes.sumOf { it.box.onShelfPcs }))
                }
            }
            item { Text(stringResource(R.string.lookup_showing_n_of, boxes.size, boxes.size), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant) }
            items(boxes.size, key = { boxes[it].box.id }) { i ->
                val pb = boxes[i]
                BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs, locations.firstOrNull { it.id == pb.box.locationId }?.label(),
                    receivedDate = pb.box.receivedDate, shelvedDate = pb.box.shelvedDate,
                    note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) }, onClick = { nav.navigate(Routes.box(pb.box.id)) })
            }
        }
    }
}

/** M104 "Theo dõi box": thẻ đầu (mã Bold 28, badge trạng thái, sản phẩm · quy cách, lô/kệ, vị trí hiện tại, tình trạng) + dòng thời gian "Lịch sử box". */
@Composable
fun BoxDetailScreen(nav: NavController, vm: LookupViewModel = hiltViewModel()) {
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    LaunchedEffect(vm.boxId) { vm.loadDetail() }
    val pb = vm.boxId?.let { projection?.boxes?.get(it) }
    val d = vm.detail
    val server = d?.value
    ScreenScaffold(stringResource(R.string.lookup_box_tracking), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (pb == null && server == null && !vm.loadingDetail) {
                item { NoResults(stringResource(R.string.lookup_no_data_title), stringResource(R.string.lookup_no_data_message)) }
                return@PageColumn
            }
            if (pb != null) {
                val b = pb.box
                if (pb.isProjected) item {
                    Banner(BannerKind.INFO, stringResource(R.string.projected_after, pb.pendingReceiptNumber ?: ""), stringResource(R.string.projection_message))
                }
                item {
                    SanovaCard(contentPadding = PaddingValues(Spacing.lg)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(b.boxCode, style = MaterialTheme.typography.headlineMedium, color = SanovaColors.OnSurface, modifier = Modifier.weight(1f))
                            if (b.state == BoxStates.ON_SHELF) Pill(stringResource(R.string.box_state_on_shelf), SanovaColors.PrimaryContainer, SanovaColors.OnPrimaryContainer)
                            else Pill(stringResource(R.string.box_state_issued))
                        }
                        Text(stringResource(R.string.lookup_box_product_pack, b.productCode, b.packSize), style = MaterialTheme.typography.bodyMedium,
                            color = SanovaColors.OnSurfaceVariant)
                        Spacer(Modifier.height(Spacing.md))
                        Row {
                            Text(stringResource(R.string.scan_batch_line, Fmt.date(b.receivedDate)), style = MaterialTheme.typography.bodySmall,
                                color = SanovaColors.OnSurfaceVariant, modifier = Modifier.weight(1f))
                            b.shelvedDate?.let { Text(stringResource(R.string.lookup_box_shelved, Fmt.date(it)), style = MaterialTheme.typography.bodySmall,
                                color = SanovaColors.OnSurfaceVariant) }
                        }
                        Spacer(Modifier.height(Spacing.xs))
                        Row(Modifier.padding(vertical = 6.dp)) {
                            Text(stringResource(R.string.lookup_box_current_location), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            Text(b.locationId?.let { id -> locations.firstOrNull { it.id == id }?.label() } ?: "—", style = MaterialTheme.typography.labelMedium,
                                color = SanovaColors.OnSurface)
                        }
                        Row(Modifier.padding(vertical = 6.dp)) {
                            Text(stringResource(R.string.box_note_condition), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            Text(if (b.onShelfPcs >= b.packSize) stringResource(R.string.box_note_normal) else stringResource(R.string.lookup_box_partial, b.onShelfPcs),
                                style = MaterialTheme.typography.labelMedium, color = SanovaColors.Primary)
                        }
                    }
                }
            }
            if (vm.loadingDetail) item { LoadingBlock(stringResource(R.string.box_loading_history)) }
            if (d != null && d.fromCache) item { OfflineBanner(savedAt = d.savedAt) }
            if (d != null && d.value == null && d.error != null) item {
                Banner(BannerKind.WARNING, stringResource(R.string.box_history_unavailable), errorText(d.error))
            }
            if (server != null && server.history.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.box_history)) }
                item {
                    Column {
                        server.history.forEachIndexed { i, h ->
                            val rid = h.receiptId
                            val at = parseInstant(h.committedAt)
                            BoxHistoryItem(
                                time = at?.let { "${Fmt.time(it)} · ${Fmt.date(h.businessDate).take(5)}" } ?: Fmt.date(h.businessDate),
                                title = h.receiptType?.let { receiptTypeLabel(it) } ?: h.kind,
                                detail = if (h.restricted) stringResource(R.string.box_history_restricted)
                                else listOfNotNull(h.locationCode, (if (h.deltaPcs > 0) "+" else "") + pcsText(h.deltaPcs), h.receiptNumber).joinToString(" · "),
                                last = i == server.history.lastIndex,
                                onClick = if (!h.restricted && rid != null) ({ nav.navigate(Routes.timeline(rid)) }) else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Mốc lịch sử box (M104): chấm teal + đường nối #DCE5E8; giờ R12, tiêu đề Bold 16, chi tiết R12. */
@Composable
private fun BoxHistoryItem(time: String, title: String, detail: String, last: Boolean, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Column(Modifier.width(16.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(Spacing.xs))
            Box(Modifier.size(8.dp).background(SanovaColors.Primary, CircleShape))
            if (!last) Box(Modifier.width(1.5.dp).weight(1f).background(SanovaColors.OutlineVariant))
        }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else Spacing.lg)) {
            Text(time, style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
            Spacer(Modifier.height(Spacing.xs))
            Text(title, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
        }
    }
}
