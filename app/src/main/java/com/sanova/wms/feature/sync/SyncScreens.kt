package com.sanova.wms.feature.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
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
import com.sanova.wms.feature.receipt.ReceiptCard
import com.sanova.wms.feature.receipt.parseErrors
import com.sanova.wms.feature.receipt.receiptTypeIcon
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BottomBarSurface
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.NoResults
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.Pill
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.SanovaChip
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SecondaryButton
import com.sanova.wms.ui.components.StatusBadge
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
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

/**
 * M113 (chờ đồng bộ, chọn phiếu), M114 (cần xử lý), M120 (ngoại tuyến), M122 (rỗng): phạm vi + mốc dữ liệu, chip "Chờ đồng bộ" /
 * "Cần xử lý", thẻ phiếu có ô chọn; nút "Đồng bộ n phiếu" (ngoại tuyến: "Đồng bộ khi có mạng").
 */
@Composable
fun SyncScreen(nav: NavController, vm: SyncViewModel = hiltViewModel()) {
    val queue by vm.queue.collectAsState()
    val online by vm.online.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val pending = queue.filter { it.receipt.businessStatus == BusinessStatus.PENDING_SYNC.name }
    val needs = queue.filter { it.receipt.businessStatus == BusinessStatus.NEEDS_ACTION.name && it.receipt.replacedByLocalId == null }
    // Lựa chọn chỉ giữ các phiếu còn chờ.
    LaunchedEffect(pending.map { it.receipt.localId }) {
        vm.selected.removeAll { id -> pending.none { it.receipt.localId == id } }
    }
    val count = vm.selected.size
    val openBatch: (String) -> Unit = { nav.navigate(Routes.syncProgress(it)) }
    ScreenScaffold(stringResource(R.string.sync_title), onBack = null, actions = {
        TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { nav.navigate(Routes.LOADING_DATA) }, iconSize = 28.dp)
    }, bottomBar = {
        if (tab == 0 && pending.isNotEmpty()) {
            if (online) BottomActions(
                primaryText = if (count > 0) stringResource(R.string.sync_send_n, count) else stringResource(R.string.sync_send),
                onPrimary = { vm.start(false, openBatch) }, primaryEnabled = count > 0, loading = vm.busy,
            ) else BottomActions(
                primaryText = stringResource(R.string.sync_send_when_online),
                onPrimary = { vm.start(true, openBatch) }, primaryEnabled = count > 0, loading = vm.busy,
            )
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            if (online) item {
                Text(stringResource(R.string.sync_scope, vm.warehouseCode, vm.employee), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                Spacer(Modifier.height(Spacing.md))
                DataStamp(cursor?.lastSuccessAt)
            } else item {
                Banner(BannerKind.WARNING, stringResource(R.string.saved_offline_title),
                    cursor?.lastSuccessAt?.let { stringResource(R.string.saved_offline_message, Fmt.dateTime(it)) })
            }
            item {
                Row(Modifier.padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    SanovaChip(stringResource(R.string.sync_tab_pending), tab == 0, { tab = 0 })
                    SanovaChip(stringResource(R.string.sync_tab_needs_action), tab == 1, { tab = 1 })
                }
            }
            val list = if (tab == 0) pending else needs
            if (list.isEmpty()) item {
                NoResults(stringResource(if (tab == 0) R.string.sync_empty_pending else R.string.sync_empty_needs), stringResource(R.string.sync_empty_hint))
            }
            items(list.size, key = { list[it].receipt.localId }) { i ->
                val r = list[i].receipt
                if (tab == 0) {
                    val sending = r.transportState == TransportState.SENDING.name
                    ReceiptCard(r, showCreator = true, onClick = { nav.navigate(Routes.receipt(r.localId)) },
                        selected = r.localId in vm.selected, onToggle = if (sending) null else ({ vm.toggle(r.localId) }))
                } else NeedsActionCard(r) { nav.navigate(Routes.receipt(r.localId)) }
            }
            if (!online && tab == 0 && pending.isNotEmpty()) item {
                Banner(BannerKind.INFO, stringResource(R.string.sync_offline_title), stringResource(R.string.sync_offline_message), Modifier.padding(top = Spacing.sm),
                    icon = SanovaIcons.Sync)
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

/** Thẻ phiếu cần xử lý (M114): icon cảnh báo teal, mã Bold 16, nội dung lỗi R14, badge "Cần xử lý", mũi tên phải. */
@Composable
private fun NeedsActionCard(r: ReceiptEntity, onClick: () -> Unit) {
    SanovaCard(onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(SanovaIcons.Warning, contentDescription = null, tint = SanovaColors.Primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(r.serverNumber ?: r.localNumber, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(Spacing.xs))
                Text(parseErrors(r.errorsJson).firstOrNull()?.let { errorText(it.code, it.params ?: emptyMap(), it.message) } ?: stringResource(R.string.receipt_needs_action_message),
                    style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                Spacer(Modifier.height(Spacing.sm))
                StatusBadge(r.businessStatus, r.transportState)
            }
            Icon(SanovaIcons.ChevronRight, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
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

/**
 * M117 "Đang đồng bộ": thẻ tiến trình "Đã nhận kết quả n / m phiếu", thẻ kết quả từng phiếu; M118 "Kết quả đồng bộ": thẻ đợt
 * (Đã cập nhật / Cần xử lý / Chờ xác minh) + thẻ phiếu. Đi ra rồi quay lại vẫn xem được kết quả.
 */
@Composable
fun SyncProgressScreen(nav: NavController, vm: SyncProgressViewModel = hiltViewModel()) {
    val batch by vm.batch.collectAsState()
    val rows by vm.rows.collectAsState()
    val b = batch
    val running = b != null && b.finishedAt == null
    val unknownCount = rows.count { it.second.businessStatus == BusinessStatus.PENDING_SYNC.name && it.second.transportState == TransportState.UNKNOWN_RESULT.name }
    ScreenScaffold(stringResource(if (running) R.string.sync_progress_title else R.string.sync_result_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (running) BottomBarSurface { SecondaryButton(stringResource(R.string.sync_view_batch_result), {}, Modifier.fillMaxWidth(), enabled = false) }
        else BottomActions(stringResource(R.string.receipt_open_queue), { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            if (b != null) item {
                SanovaCard(Modifier.padding(bottom = Spacing.sm)) {
                    if (running) {
                        val done = rows.count { it.second.businessStatus != BusinessStatus.PENDING_SYNC.name }
                        Text(stringResource(R.string.sync_processing), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        Spacer(Modifier.height(Spacing.sm))
                        Row {
                            Text(stringResource(R.string.loading_received), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            Text(stringResource(R.string.sync_progress_count, done, b.total), style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface,
                                modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        LinearProgressIndicator(progress = { if (b.total == 0) 0f else done.toFloat() / b.total }, modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = SanovaColors.Primary, trackColor = SanovaColors.NeutralContainer, drawStopIndicator = {})
                    } else {
                        Text(stringResource(R.string.sync_batch_header, Fmt.shortDateTime(b.startedAt), b.total), style = MaterialTheme.typography.titleMedium,
                            color = SanovaColors.OnSurface)
                        Spacer(Modifier.height(Spacing.xs))
                        KeyValue(stringResource(R.string.sync_count_committed), stringResource(R.string.sync_n_receipts, rows.count { it.second.businessStatus == BusinessStatus.SYNCED.name }))
                        KeyValue(stringResource(R.string.sync_count_needs_action), stringResource(R.string.sync_n_receipts, rows.count { it.second.businessStatus == BusinessStatus.NEEDS_ACTION.name }))
                        KeyValue(stringResource(R.string.sync_count_unknown), stringResource(R.string.sync_n_receipts, unknownCount))
                    }
                }
            }
            if (b?.state == "SESSION_EXPIRED") item { Banner(BannerKind.WARNING, stringResource(R.string.err_session_expired), stringResource(R.string.sync_session_expired_hint)) }
            items(rows.size) { i ->
                val (_, r) = rows[i]
                if (running) ProgressRowCard(r) { nav.navigate(Routes.receipt(r.localId)) }
                else ReceiptCard(r, showCreator = true, onClick = { nav.navigate(Routes.receipt(r.localId)) })
            }
            if (running && unknownCount > 0) item {
                Banner(BannerKind.INFO, stringResource(R.string.sync_keep_on_device_title), stringResource(R.string.sync_keep_on_device), Modifier.padding(top = Spacing.sm),
                    icon = SanovaIcons.Save)
            }
        }
    }
}

/** Thẻ kết quả trong lúc đồng bộ (M117): icon trạng thái, mã Bold 16, mô tả R14, badge; mũi tên phải. */
@Composable
private fun ProgressRowCard(r: ReceiptEntity, onClick: () -> Unit) {
    val synced = r.businessStatus == BusinessStatus.SYNCED.name
    val needs = r.businessStatus == BusinessStatus.NEEDS_ACTION.name
    SanovaCard(onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (synced) SanovaIcons.CheckCircle else if (needs) SanovaIcons.Warning else SanovaIcons.Sync, contentDescription = null,
                tint = if (synced) SanovaColors.Primary else SanovaColors.OnSurface, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(r.serverNumber ?: r.localNumber, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(Spacing.xs))
                Text(when {
                    synced -> stringResource(R.string.sync_row_committed)
                    needs -> parseErrors(r.errorsJson).firstOrNull()?.let { errorText(it.code, it.params ?: emptyMap(), it.message) } ?: stringResource(R.string.receipt_needs_action_message)
                    else -> stringResource(R.string.sync_row_processing)
                }, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                Spacer(Modifier.height(Spacing.sm))
                if (synced || needs) StatusBadge(r.businessStatus, r.transportState) else Pill(stringResource(R.string.sync_row_processing_badge))
            }
            Icon(SanovaIcons.ChevronRight, contentDescription = null, tint = SanovaColors.OnSurfaceVariant, modifier = Modifier.size(24.dp))
        }
    }
}
