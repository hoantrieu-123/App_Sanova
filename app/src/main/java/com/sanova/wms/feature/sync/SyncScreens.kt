package com.sanova.wms.feature.sync

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.QueueItem
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.repo.SyncRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.TransportState
import com.sanova.wms.feature.receipt.parseErrors
import com.sanova.wms.feature.receipt.receiptTypeIcon
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.StatusBadge
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SyncViewModel @Inject constructor(
    private val sync: SyncRepository,
    private val catalog: CatalogRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val aid = active?.account?.id ?: ""
    val wid = active?.warehouse?.warehouseId ?: ""
    val warehouseCode = active?.warehouse?.code ?: ""
    val employee = active?.account?.employeeCode ?: ""
    val queue = sync.queue(aid, wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val online = connectivity.online
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val latestBatch = sync.latestBatch(aid, wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val selected = mutableStateListOf<String>()
    var missing by mutableStateOf<List<ReceiptEntity>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set

    fun toggle(id: String) { if (id in selected) selected.remove(id) else selected.add(id) }

    fun start(whenOnline: Boolean, onBatch: (String) -> Unit) {
        if (busy || selected.isEmpty()) return
        viewModelScope.launch {
            busy = true
            val miss = sync.missingParents(selected.toList())
            if (miss.isNotEmpty()) {
                missing = miss
            } else {
                sync.startSync(selected.toList(), whenOnline)?.let { id -> selected.clear(); onBatch(id) }
            }
            busy = false
        }
    }

    fun includeParents(whenOnline: Boolean, onBatch: (String) -> Unit) {
        missing.forEach { if (it.localId !in selected) selected.add(0, it.localId) }
        missing = emptyList()
        start(whenOnline, onBatch)
    }

    fun dismissMissing() { missing = emptyList() }
    fun verify(localId: String) = viewModelScope.launch { sync.verify(localId) }
    fun refresh() = viewModelScope.launch { catalog.pull(wid) }
}

@Composable
fun SyncScreen(nav: NavController, vm: SyncViewModel = hiltViewModel()) {
    val queue by vm.queue.collectAsState()
    val online by vm.online.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val latest by vm.latestBatch.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val pending = queue.filter { it.receipt.businessStatus == BusinessStatus.PENDING_SYNC.name }
    val needs = queue.filter { it.receipt.businessStatus == BusinessStatus.NEEDS_ACTION.name && it.receipt.replacedByLocalId == null }
    // Lựa chọn chỉ giữ các phiếu còn chờ.
    androidx.compose.runtime.LaunchedEffect(pending.map { it.receipt.localId }) {
        vm.selected.removeAll { id -> pending.none { it.receipt.localId == id } }
    }
    val count = vm.selected.size
    val openBatch: (String) -> Unit = { nav.navigate(Routes.syncProgress(it)) }
    ScreenScaffold(stringResource(R.string.sync_title), onBack = null, actions = {
        IconButton(onClick = { vm.refresh() }, enabled = online) { Icon(Icons.Filled.Download, stringResource(R.string.cd_download_data)) }
    }, bottomBar = {
        if (tab == 0 && pending.isNotEmpty()) {
            if (online) BottomActions(
                primaryText = if (count > 0) stringResource(R.string.sync_send_n, count) else stringResource(R.string.sync_send),
                onPrimary = { vm.start(false, openBatch) }, primaryEnabled = count > 0, loading = vm.busy,
                hint = if (count == 0) stringResource(R.string.sync_select_hint) else null,
            ) else BottomActions(
                primaryText = stringResource(R.string.sync_send_when_online),
                onPrimary = { vm.start(true, openBatch) }, primaryEnabled = count > 0, loading = vm.busy,
                hint = stringResource(R.string.sync_needs_network),
            )
        }
    }) { padding ->
        PageColumn(padding) {
            item {
                Text(stringResource(R.string.sync_scope, vm.warehouseCode, vm.employee), style = MaterialTheme.typography.titleSmall)
                DataStamp(cursor?.lastSuccessAt)
            }
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            latest?.let { b ->
                item {
                    TextButton(onClick = { nav.navigate(Routes.syncProgress(b.id)) }) {
                        Text(stringResource(R.string.sync_latest_batch, Fmt.time(b.startedAt), b.committed, b.needsAction, b.unknown))
                    }
                }
            }
            item {
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.sync_tab_pending, pending.size)) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.sync_tab_needs_action, needs.size)) })
                }
            }
            val list = if (tab == 0) pending else needs
            if (list.isEmpty()) item {
                EmptyState(Icons.Outlined.CloudDone, stringResource(if (tab == 0) R.string.sync_empty_pending else R.string.sync_empty_needs), null)
            } else if (tab == 0) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.sync_selected_count, count), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = {
                            vm.selected.clear()
                            vm.selected.addAll(pending.filter { it.receipt.transportState != TransportState.SENDING.name }.map { it.receipt.localId })
                        }) { Text(stringResource(R.string.common_select_all)) }
                    }
                }
            }
            items(list.size, key = { list[it].receipt.localId }) { i ->
                QueueRow(list[i], selectable = tab == 0, selected = list[i].receipt.localId in vm.selected,
                    onToggle = { vm.toggle(list[i].receipt.localId) }, onOpen = { nav.navigate(Routes.receipt(list[i].receipt.localId)) },
                    onVerify = if (online) ({ vm.verify(list[i].receipt.localId) }) else null)
            }
        }
    }
    if (vm.missing.isNotEmpty()) {
        ConfirmDialog(
            title = stringResource(R.string.sync_dependency_title),
            message = stringResource(R.string.sync_dependency_message, vm.missing.joinToString(", ") { it.localNumber }),
            confirmText = stringResource(R.string.sync_dependency_include),
            onConfirm = { vm.includeParents(!online, openBatch) },
            onDismiss = { vm.dismissMissing() },
        )
    }
}

@Composable
private fun QueueRow(item: QueueItem, selectable: Boolean, selected: Boolean, onToggle: () -> Unit, onOpen: () -> Unit, onVerify: (() -> Unit)?) {
    val r = item.receipt
    val sending = r.transportState == TransportState.SENDING.name
    SanovaCard(onClick = onOpen, selected = selected) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectable) Checkbox(checked = selected, onCheckedChange = { onToggle() }, enabled = !sending)
            Icon(receiptTypeIcon(r.type), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(r.localNumber, style = MaterialTheme.typography.titleMedium)
                Text("${receiptTypeLabel(r.type)} · ${pcsText(r.totalPcs)}", style = MaterialTheme.typography.bodyMedium)
                Text(Fmt.shortDateTime(r.savedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.businessStatus == BusinessStatus.NEEDS_ACTION.name) {
                    parseErrors(r.errorsJson).firstOrNull()?.let { Text(errorText(it.code, it.params ?: emptyMap(), it.message), style = MaterialTheme.typography.bodySmall) }
                } else if (r.lastTransportError != null && r.transportState != TransportState.DONE.name) {
                    Text(errorText(r.lastTransportError), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusBadge(r.businessStatus, r.transportState)
                if (r.transportState == TransportState.UNKNOWN_RESULT.name && onVerify != null) TextButton(onClick = onVerify) { Text(stringResource(R.string.sync_verify)) }
            }
        }
    }
}

@HiltViewModel
class SyncProgressViewModel @Inject constructor(savedState: SavedStateHandle, sync: SyncRepository, receipts: ReceiptRepository, session: SessionManager) : ViewModel() {
    private val batchId: String = savedState["batchId"] ?: ""
    private val active = session.active
    val batch = sync.batch(batchId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val rows = combine(sync.batchItems(batchId), receipts.receipts(active?.account?.id ?: "", active?.warehouse?.warehouseId ?: "")) { items, rs ->
        items.mapNotNull { i -> rs.firstOrNull { it.localId == i.receiptLocalId }?.let { i to it } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

/** Tiến trình không khóa toàn app: đi ra rồi quay lại vẫn xem được kết quả từng phiếu. Tổng khớp danh sách. */
@Composable
fun SyncProgressScreen(nav: NavController, vm: SyncProgressViewModel = hiltViewModel()) {
    val batch by vm.batch.collectAsState()
    val rows by vm.rows.collectAsState()
    val b = batch
    val running = b != null && b.finishedAt == null
    ScreenScaffold(stringResource(if (running) R.string.sync_progress_title else R.string.sync_result_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.receipt_open_queue), { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding) {
            if (b != null) item {
                SanovaCard {
                    Text(stringResource(R.string.sync_batch_header, Fmt.time(b.startedAt), b.total), style = MaterialTheme.typography.titleMedium)
                    val done = rows.count { it.second.businessStatus != BusinessStatus.PENDING_SYNC.name }
                    if (running) {
                        Text(stringResource(R.string.sync_progress_count, done, b.total), style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { if (b.total == 0) 0f else done.toFloat() / b.total }, modifier = Modifier.fillMaxWidth())
                    }
                    KeyValue(stringResource(R.string.sync_count_committed), "${rows.count { it.second.businessStatus == BusinessStatus.SYNCED.name }}")
                    KeyValue(stringResource(R.string.sync_count_needs_action), "${rows.count { it.second.businessStatus == BusinessStatus.NEEDS_ACTION.name }}")
                    KeyValue(stringResource(R.string.sync_count_unknown), "${rows.count { it.second.businessStatus == BusinessStatus.PENDING_SYNC.name && it.second.transportState == TransportState.UNKNOWN_RESULT.name }}")
                    KeyValue(stringResource(R.string.sync_count_waiting), "${rows.count { it.second.businessStatus == BusinessStatus.PENDING_SYNC.name && it.second.transportState != TransportState.UNKNOWN_RESULT.name }}")
                }
            }
            if (b?.state == "SESSION_EXPIRED") item { Banner(BannerKind.WARNING, stringResource(R.string.err_session_expired), stringResource(R.string.sync_session_expired_hint)) }
            items(rows.size) { i ->
                val (_, r) = rows[i]
                SanovaCard(onClick = { nav.navigate(Routes.receipt(r.localId)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.serverNumber ?: r.localNumber, style = MaterialTheme.typography.titleMedium)
                            Text("${receiptTypeLabel(r.type)} · ${pcsText(r.totalPcs)}", style = MaterialTheme.typography.bodyMedium)
                            if (r.businessStatus == BusinessStatus.SYNCED.name) Text(stringResource(R.string.sync_row_committed), style = MaterialTheme.typography.bodySmall)
                            if (r.cacheRefreshFailed) Text(stringResource(R.string.sync_cache_refresh_failed), style = MaterialTheme.typography.bodySmall)
                        }
                        StatusBadge(r.businessStatus, r.transportState)
                    }
                }
            }
            if (rows.any { it.second.transportState == TransportState.UNKNOWN_RESULT.name }) item {
                Banner(BannerKind.INFO, stringResource(R.string.sync_keep_on_device_title), stringResource(R.string.sync_keep_on_device))
            }
        }
    }
}
