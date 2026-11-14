@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.lookup

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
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
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.DataStamp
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
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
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

@Composable
fun LookupScreen(nav: NavController, showBack: Boolean, vm: LookupViewModel = hiltViewModel()) {
    val projection by vm.projection.collectAsState()
    val products by vm.products.collectAsState()
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val online by vm.isOnline.collectAsState()
    var notFound by remember { mutableStateOf<String?>(null) }
    ScanResultEffect(nav) { hits ->
        val code = hits.firstOrNull()?.code ?: return@ScanResultEffect
        val id = vm.boxIdForCode(code)
        if (id != null) nav.navigate(Routes.box(id)) else { vm.query = code; notFound = code }
    }
    ScreenScaffold(stringResource(R.string.lookup_title), onBack = if (showBack) ({ nav.popBackStack() }) else null) { padding ->
        PageColumn(padding) {
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) } else item { DataStamp(cursor?.lastSuccessAt) }
            item {
                TextInput(stringResource(R.string.lookup_search_hint), vm.query, { vm.query = it.take(32) }, trailing = {
                    IconButton(onClick = { nav.navigate(Routes.scan(ScanPurpose.LOOKUP_BOX.name)) }) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = stringResource(R.string.cd_scan_box))
                    }
                })
            }
            notFound?.let { code -> item { Banner(BannerKind.WARNING, stringResource(R.string.lookup_box_not_in_cache, code), stringResource(R.string.lookup_no_cache_hint)) } }
            if (projection == null || cursor == null) {
                item { EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.data_none), stringResource(R.string.lookup_no_cache_hint)) }
            } else if (vm.query.isBlank()) {
                val onShelf = vm.onShelfBoxes()
                item { SectionTitle(stringResource(R.string.lookup_by_product)) }
                items(products.size, key = { "p" + products[it].id }) { i ->
                    val p = products[i]
                    val boxes = onShelf.filter { it.box.productId == p.id }
                    NavRow(p.canonicalCode, "${boxText(boxes.size)} · ${pcsText(boxes.sumOf { it.box.onShelfPcs })}", null, { nav.navigate(Routes.product(p.id)) })
                }
                item { SectionTitle(stringResource(R.string.lookup_by_shelf)) }
                items(shelves.size, key = { "s" + shelves[it].id }) { i ->
                    val s = shelves[i]
                    val locs = locations.filter { it.shelfId == s.id }
                    SanovaCard {
                        Text(s.code + if (!s.active) " · " + stringResource(R.string.common_inactive) else "", style = MaterialTheme.typography.titleMedium)
                        locs.forEach { l ->
                            val occ = projection?.occupancy?.get(l.id) ?: l.occupiedSlots
                            NavRow(l.code, stringResource(R.string.location_occupancy, occ, l.capacitySlots), null, { nav.navigate(Routes.location(l.id)) })
                        }
                    }
                }
            } else {
                val boxes = vm.searchBoxes()
                val locs = vm.searchLocations()
                val prods = vm.searchProducts()
                if (boxes.isEmpty() && locs.isEmpty() && prods.isEmpty()) item {
                    EmptyState(Icons.AutoMirrored.Filled.ManageSearch, stringResource(R.string.lookup_no_result), stringResource(R.string.lookup_no_result_hint))
                }
                if (prods.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.lookup_products)) }
                    items(prods.size, key = { "p" + prods[it].id }) { i -> NavRow(prods[i].canonicalCode, prods[i].name, null, { nav.navigate(Routes.product(prods[i].id)) }) }
                }
                if (locs.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.lookup_locations)) }
                    items(locs.size, key = { "l" + locs[it].id }) { i ->
                        val l = locs[i]
                        NavRow(l.code, stringResource(R.string.location_occupancy, projection?.occupancy?.get(l.id) ?: l.occupiedSlots, l.capacitySlots), null,
                            { nav.navigate(Routes.location(l.id)) })
                    }
                }
                if (boxes.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.lookup_boxes)) }
                    items(boxes.size, key = { "b" + boxes[it].box.id }) { i ->
                        val pb = boxes[i]
                        BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs,
                            if (pb.onShelf) locations.firstOrNull { it.id == pb.box.locationId }?.code else stringResource(R.string.box_state_issued),
                            receivedDate = pb.box.receivedDate, note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) },
                            onClick = { nav.navigate(Routes.box(pb.box.id)) })
                    }
                }
            }
        }
    }
}

@Composable
fun LocationDetailScreen(nav: NavController, vm: LookupViewModel = hiltViewModel()) {
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val products by vm.products.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val l = locations.firstOrNull { it.id == vm.locationId }
    ScreenScaffold(l?.code ?: stringResource(R.string.lookup_location), onBack = { nav.popBackStack() }, actions = {
        if (vm.isTeamLeader && l != null) {
            IconButton(onClick = { nav.navigate(Routes.label(l.id)) }) { Icon(Icons.Filled.QrCode2, stringResource(R.string.label_title)) }
            IconButton(onClick = { nav.navigate(Routes.tierForm(l.shelfId, l.id)) }) { Icon(Icons.Filled.Edit, stringResource(R.string.common_edit)) }
        }
    }) { padding ->
        PageColumn(padding) {
            if (l == null) {
                item { EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.data_none), stringResource(R.string.lookup_no_cache_hint)) }
                return@PageColumn
            }
            item { DataStamp(cursor?.lastSuccessAt) }
            val boxes = projection?.boxes?.values?.filter { it.onShelf && it.box.locationId == l.id }?.sortedBy { it.box.boxCode } ?: emptyList()
            val projected = projection?.occupancy?.get(l.id) ?: l.occupiedSlots
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.field_shelf), l.shelfCode)
                    KeyValue(stringResource(R.string.field_tier), "${l.tierCode} · ${l.tierName}")
                    KeyValue(stringResource(R.string.location_capacity), boxText(l.capacitySlots))
                    KeyValue(stringResource(R.string.location_confirmed_occupied), boxText(l.occupiedSlots))
                    if (projected != l.occupiedSlots) KeyValue(stringResource(R.string.location_projected_occupied), boxText(projected))
                    KeyValue(stringResource(R.string.location_free), boxText((l.capacitySlots - projected).coerceAtLeast(0)), emphasis = true)
                    KeyValue(stringResource(R.string.location_total_pcs), pcsText(boxes.sumOf { it.box.onShelfPcs }))
                    KeyValue(stringResource(R.string.location_allowed_products), if (l.allowedProductIds.isBlank()) stringResource(R.string.location_all_products)
                        else l.allowedProductIds.split(',').mapNotNull { id -> products.firstOrNull { it.id == id }?.canonicalCode }.joinToString(", "))
                    if (!l.active) Text(stringResource(R.string.location_inactive), color = MaterialTheme.colorScheme.error)
                }
            }
            if (projected != l.occupiedSlots) item {
                Banner(BannerKind.INFO, stringResource(R.string.projection_title), stringResource(R.string.projection_message))
            }
            item { SectionTitle(stringResource(R.string.lookup_boxes_here, boxes.size)) }
            items(boxes.size, key = { boxes[it].box.id }) { i ->
                val pb = boxes[i]
                BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs, null, receivedDate = pb.box.receivedDate, shelvedDate = pb.box.shelvedDate,
                    note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) }, onClick = { nav.navigate(Routes.box(pb.box.id)) })
            }
        }
    }
}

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
                item { EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.data_none), stringResource(R.string.lookup_no_cache_hint)) }
                return@PageColumn
            }
            item { DataStamp(cursor?.lastSuccessAt) }
            val boxes = projection?.boxes?.values?.filter { it.onShelf && it.box.productId == p.id } ?: emptyList()
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.product_name), p.name)
                    KeyValue(stringResource(R.string.product_prefix), p.boxPrefix)
                    KeyValue(stringResource(R.string.product_default_pack), pcsText(p.defaultPackSize))
                    if (p.aliases.isNotBlank()) KeyValue(stringResource(R.string.product_aliases), p.aliases.split(',').joinToString(", ") { it.substringAfter(':') })
                    KeyValue(stringResource(R.string.product_on_shelf), "${boxText(boxes.size)} · ${pcsText(boxes.sumOf { it.box.onShelfPcs })}", emphasis = true)
                }
            }
            val byLoc = boxes.groupBy { it.box.locationId }.toList().sortedBy { (id, _) -> locations.firstOrNull { it.id == id }?.code }
            item { SectionTitle(stringResource(R.string.product_by_location)) }
            items(byLoc.size) { i ->
                val (locId, list) = byLoc[i]
                NavRow(locations.firstOrNull { it.id == locId }?.code ?: "—", "${boxText(list.size)} · ${pcsText(list.sumOf { it.box.onShelfPcs })}", null,
                    { locId?.let { nav.navigate(Routes.location(it)) } })
            }
            item { SectionTitle(stringResource(R.string.lookup_boxes)) }
            val sorted = boxes.sortedBy { it.box.boxCode }
            items(sorted.size, key = { sorted[it].box.id }) { i ->
                val pb = sorted[i]
                BoxRow(pb.box.boxCode, pb.box.productCode, pb.box.onShelfPcs, locations.firstOrNull { it.id == pb.box.locationId }?.code,
                    receivedDate = pb.box.receivedDate, note = pb.pendingReceiptNumber?.let { stringResource(R.string.projected_after, it) },
                    onClick = { nav.navigate(Routes.box(pb.box.id)) })
            }
        }
    }
}

@Composable
fun BoxDetailScreen(nav: NavController, vm: LookupViewModel = hiltViewModel()) {
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    LaunchedEffect(vm.boxId) { vm.loadDetail() }
    val pb = vm.boxId?.let { projection?.boxes?.get(it) }
    val d = vm.detail
    val server = d?.value
    val title = pb?.box?.boxCode ?: server?.box?.boxCode ?: stringResource(R.string.lookup_box)
    ScreenScaffold(title, onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            if (pb == null && server == null && !vm.loadingDetail) {
                item { EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.data_none), stringResource(R.string.lookup_no_cache_hint)) }
                return@PageColumn
            }
            if (pb != null) {
                val b = pb.box
                if (pb.isProjected) item {
                    Banner(BannerKind.INFO, stringResource(R.string.projected_after, pb.pendingReceiptNumber ?: ""), stringResource(R.string.projection_message))
                }
                item {
                    SanovaCard {
                        KeyValue(stringResource(R.string.field_product), b.productCode)
                        KeyValue(stringResource(R.string.box_state), stringResource(if (b.state == BoxStates.ON_SHELF) R.string.box_state_on_shelf else R.string.box_state_issued))
                        KeyValue(stringResource(R.string.field_location), b.locationId?.let { id -> locations.firstOrNull { it.id == id }?.code } ?: "—")
                        KeyValue(stringResource(R.string.box_on_shelf_pcs), pcsText(b.onShelfPcs), emphasis = true)
                        KeyValue(stringResource(R.string.field_pack_size), pcsText(b.packSize))
                        KeyValue(stringResource(R.string.field_received_date), Fmt.date(b.receivedDate))
                        KeyValue(stringResource(R.string.field_shelved_date), Fmt.date(b.shelvedDate))
                        b.externalBatchCode?.let { KeyValue(stringResource(R.string.field_batch_code), it) }
                        server?.sourceBoxCode?.let { KeyValue(stringResource(R.string.box_source_box), it) }
                    }
                }
            }
            if (vm.loadingDetail) item { LoadingBlock(stringResource(R.string.box_loading_history)) }
            if (d != null && d.fromCache) item { OfflineBanner(savedAt = d.savedAt) }
            if (d != null && d.value == null && d.error != null) item {
                Banner(BannerKind.WARNING, stringResource(R.string.box_history_unavailable), errorText(d.error))
            }
            if (server != null) {
                item { SectionTitle(stringResource(R.string.box_history)) }
                items(server.history.size, key = { server.history[it].movementId }) { i ->
                    val h = server.history[i]
                    val rid = h.receiptId
                    SanovaCard(onClick = if (!h.restricted && rid != null) ({ nav.navigate(Routes.timeline(rid)) }) else null) {
                        Text("${Fmt.date(h.businessDate)} · ${h.receiptType?.let { receiptTypeLabel(it) } ?: h.kind}", style = MaterialTheme.typography.titleSmall)
                        Text(listOfNotNull(h.locationCode, (if (h.deltaPcs > 0) "+" else "") + pcsText(h.deltaPcs)).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium)
                        Text(if (h.restricted) stringResource(R.string.box_history_restricted)
                            else listOfNotNull(h.receiptNumber, h.creatorName, Fmt.dateTime(parseInstant(h.committedAt))).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (server.issueLines.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.box_issue_lines)) }
                    items(server.issueLines.size, key = { server.issueLines[it].issueLineId }) { i ->
                        val il = server.issueLines[i]
                        SanovaCard {
                            Text(stringResource(R.string.return_issue_line_title, il.receiptNumber, Fmt.date(il.issueDate)), style = MaterialTheme.typography.titleSmall)
                            KeyValue(stringResource(R.string.return_issued), pcsText(il.issuedPcs))
                            KeyValue(stringResource(R.string.return_returned), pcsText(il.returnedPcs))
                            KeyValue(stringResource(R.string.return_remaining), pcsText(il.remainingPcs), emphasis = true)
                        }
                    }
                }
            }
        }
    }
}
