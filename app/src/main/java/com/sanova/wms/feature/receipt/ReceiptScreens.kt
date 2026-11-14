@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.receipt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Outbox
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import com.sanova.wms.core.data.net.ApiJson
import com.sanova.wms.core.data.net.OperationError
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.PullResult
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.repo.SyncRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.data.session.SessionState
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.ContainerKind
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.core.domain.TransportState
import com.sanova.wms.feature.home.startReceipt
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.StatusBadge
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorFix
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer

fun receiptTypeIcon(type: String): ImageVector = when (type) {
    "INBOUND" -> Icons.Filled.MoveToInbox
    "ISSUE" -> Icons.Filled.Outbox
    "TRANSFER" -> Icons.Filled.SwapHoriz
    else -> Icons.AutoMirrored.Filled.Undo
}

@Composable
fun receiptTypeLabel(type: String): String = stringResource(
    when (type) {
        "INBOUND" -> R.string.uc_inbound
        "ISSUE" -> R.string.uc_issue
        "TRANSFER" -> R.string.uc_transfer
        else -> R.string.uc_return
    },
)

fun parseErrors(json: String?): List<OperationError> =
    json?.let { runCatching { ApiJson.decodeFromString(ListSerializer(OperationError.serializer()), it) }.getOrNull() } ?: emptyList()

/** Mở phiếu: nháp → tiếp tục sửa ở màn nhập liệu; còn lại → chi tiết chỉ đọc. */
fun openReceipt(nav: NavController, r: ReceiptEntity) {
    if (r.businessStatus == BusinessStatus.DRAFT.name && r.source == "LOCAL") startReceipt(nav, ReceiptType.fromWire(r.type), r.localId)
    else nav.navigate(Routes.receipt(r.localId))
}

@Composable
fun ReceiptCard(r: ReceiptEntity, showCreator: Boolean, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    SanovaCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(receiptTypeIcon(r.type), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(r.serverNumber ?: r.localNumber, style = MaterialTheme.typography.titleMedium)
                Text("${receiptTypeLabel(r.type)} · ${pcsText(r.totalPcs)}", style = MaterialTheme.typography.bodyMedium)
                val who = if (showCreator) "${r.creatorName} · " else ""
                Text(who + Fmt.shortDateTime(r.serverReceivedAt ?: r.savedAt ?: r.createdAt), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.source == "LOCAL" && r.businessStatus != BusinessStatus.SYNCED.name) Text(stringResource(R.string.receipt_device_only),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusBadge(r.businessStatus, r.transportState)
                if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.draft_delete)) }
            }
        }
    }
}

@Composable
fun lineLocation(type: String, l: ReceiptLineEntity): String = when (type) {
    "INBOUND" -> l.destLocationCode ?: "—"
    "ISSUE" -> l.sourceLocationCode ?: "—"
    "TRANSFER" -> "${l.sourceLocationCode ?: "—"} → ${l.destLocationCode ?: "—"}"
    else -> listOfNotNull(l.destLocationCode, when (l.containerKind) {
        ContainerKind.ORIGINAL.name -> stringResource(R.string.return_container_original_short, l.boxCode)
        ContainerKind.EXISTING.name -> stringResource(R.string.return_container_existing_label)
        ContainerKind.NEW.name -> stringResource(R.string.return_container_new_short, l.newBoxCode ?: "—")
        else -> null
    }).joinToString(" · ")
}

@HiltViewModel
class ReceiptDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: ReceiptRepository,
    private val sync: SyncRepository,
    catalog: CatalogRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    val localId: String = savedState["localId"] ?: ""
    private val wid = session.active?.warehouse?.warehouseId ?: ""
    val receipt = repo.receipt(localId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val lines = repo.lines(localId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val events = repo.localEvents(localId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val departments = catalog.departments(wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val online = connectivity.online
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    fun revert(onDone: (Boolean) -> Unit) = viewModelScope.launch { onDone(repo.revertToDraft(localId)) }
    fun verify() = run { busy = true; message = sync.verify(localId); busy = false }
    fun cancelGuaranteed() = run { busy = true; message = sync.cancelGuaranteed(localId); busy = false }
    fun replacement(onCreated: (String) -> Unit) = viewModelScope.launch { repo.createReplacement(localId)?.let(onCreated) }
    fun deleteDraft(onDone: () -> Unit) = viewModelScope.launch { if (repo.deleteDraft(localId)) onDone() }

    private fun run(block: suspend () -> Unit) {
        if (busy) return
        viewModelScope.launch { block() }
    }
}

@Composable
fun ReceiptDetailScreen(nav: NavController, vm: ReceiptDetailViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val events by vm.events.collectAsState()
    val departments by vm.departments.collectAsState()
    val online by vm.online.collectAsState()
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val receipt = r ?: run {
        ScreenScaffold(stringResource(R.string.receipt_title), onBack = { nav.popBackStack() }) { p ->
            PageColumn(p) { item { EmptyState(Icons.Outlined.SearchOff, stringResource(R.string.receipt_not_found), null) } }
        }
        return
    }
    val type = receipt.type
    val errors = parseErrors(receipt.errorsJson)
    val unknown = receipt.businessStatus == BusinessStatus.PENDING_SYNC.name && receipt.transportState == TransportState.UNKNOWN_RESULT.name
    val blocked = receipt.businessStatus == BusinessStatus.PENDING_SYNC.name && receipt.transportState == TransportState.BLOCKED.name
    val neverSent = receipt.businessStatus == BusinessStatus.PENDING_SYNC.name && receipt.sentAt == null
    ScreenScaffold(
        title = receipt.serverNumber ?: receipt.localNumber,
        onBack = { nav.popBackStack() },
        bottomBar = {
            when {
                receipt.businessStatus == BusinessStatus.DRAFT.name && receipt.source == "LOCAL" ->
                    BottomActions(stringResource(R.string.receipt_continue_edit), { startReceipt(nav, ReceiptType.fromWire(type), receipt.localId) },
                        secondaryText = stringResource(R.string.draft_delete), onSecondary = { confirmDelete = true })
                unknown -> BottomActions(stringResource(R.string.sync_verify), { vm.verify() }, primaryEnabled = online, loading = vm.busy,
                    secondaryText = stringResource(R.string.sync_cancel_guaranteed), onSecondary = { confirmCancel = true },
                    hint = if (!online) stringResource(R.string.sync_needs_network) else null)
                blocked -> BottomActions(stringResource(R.string.sync_cancel_guaranteed), { confirmCancel = true }, primaryEnabled = online, loading = vm.busy)
                neverSent -> BottomActions(stringResource(R.string.receipt_open_queue), { nav.navigate(Routes.SYNC) },
                    secondaryText = stringResource(R.string.receipt_revert_to_draft), onSecondary = {
                        vm.revert { ok -> if (ok) startReceipt(nav, ReceiptType.fromWire(type), receipt.localId) }
                    })
                receipt.businessStatus == BusinessStatus.NEEDS_ACTION.name && receipt.source == "LOCAL" ->
                    if (receipt.replacedByLocalId != null) BottomActions(stringResource(R.string.receipt_view_replacement), { nav.navigate(Routes.receipt(receipt.replacedByLocalId)) })
                    else BottomActions(stringResource(R.string.receipt_create_replacement), {
                        vm.replacement { id -> startReceipt(nav, ReceiptType.fromWire(type), id) }
                    })
                receipt.serverReceiptId != null -> BottomActions(stringResource(R.string.receipt_follow_updates), { nav.navigate(Routes.timeline(receipt.serverReceiptId)) })
            }
        },
    ) { padding ->
        PageColumn(padding) {
            item {
                when {
                    receipt.businessStatus == BusinessStatus.DRAFT.name -> Banner(BannerKind.INFO, stringResource(R.string.status_draft), stringResource(R.string.receipt_draft_message))
                    unknown -> Banner(BannerKind.WARNING, stringResource(R.string.status_unknown), stringResource(R.string.receipt_unknown_message))
                    blocked -> Banner(BannerKind.WARNING, stringResource(R.string.status_blocked), errorText(receipt.lastTransportError))
                    receipt.businessStatus == BusinessStatus.PENDING_SYNC.name -> Banner(BannerKind.WARNING, stringResource(R.string.status_pending),
                        if (receipt.transportState == TransportState.RETRY_WAIT.name && receipt.lastTransportError != null) errorText(receipt.lastTransportError)
                        else stringResource(R.string.receipt_pending_message))
                    receipt.businessStatus == BusinessStatus.SYNCED.name -> Banner(BannerKind.SUCCESS, stringResource(R.string.status_synced),
                        stringResource(R.string.receipt_synced_message, Fmt.dateTime(receipt.committedAt)))
                    else -> Banner(BannerKind.ERROR, stringResource(R.string.status_needs_action),
                        errors.firstOrNull()?.let { errorText(it.code, it.params ?: emptyMap(), it.message) } ?: stringResource(R.string.receipt_needs_action_message))
                }
            }
            if (receipt.cacheRefreshFailed && receipt.businessStatus == BusinessStatus.SYNCED.name) item {
                Banner(BannerKind.INFO, stringResource(R.string.sync_cache_refresh_failed))
            }
            vm.message?.let { m -> item { Banner(BannerKind.INFO, stringResource(R.string.sync_action_result), errorText(m, fallback = m)) } }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.receipt_field_type), receiptTypeLabel(type))
                    KeyValue(stringResource(R.string.receipt_field_creator), receipt.creatorName)
                    KeyValue(stringResource(R.string.receipt_field_business_date), Fmt.date(receipt.businessDate))
                    KeyValue(stringResource(R.string.receipt_field_saved_on_device), Fmt.dateTime(receipt.savedAt))
                    KeyValue(stringResource(R.string.receipt_field_synced_at), receipt.committedAt?.let { Fmt.dateTime(it) } ?: stringResource(R.string.receipt_not_synced))
                    if (receipt.serverNumber != null) KeyValue(stringResource(R.string.receipt_field_local_number), receipt.localNumber)
                    receipt.departmentId?.let { id ->
                        KeyValue(stringResource(if (type == "RETURN") R.string.receipt_field_dept_return else R.string.receipt_field_dept_issue),
                            departments.firstOrNull { it.id == id }?.name ?: "—")
                    }
                    if (type == "RETURN") lines.firstOrNull()?.originalIssueLineId?.let { KeyValue(stringResource(R.string.receipt_field_related_issue), lines.mapNotNull { it.sourceBoxId }.distinct().size.toString()) }
                    KeyValue(stringResource(R.string.receipt_field_reason), receipt.reason.ifBlank { "—" })
                    receipt.note?.let { KeyValue(stringResource(R.string.receipt_field_note), it) }
                    KeyValue(stringResource(R.string.receipt_field_total), "${boxText(lines.size)} · ${pcsText(lines.sumOf { it.actualPcs })}", emphasis = true)
                    if (receipt.replacesLocalId != null || receipt.replacesOperationId != null) KeyValue(stringResource(R.string.receipt_field_replaces), stringResource(R.string.receipt_replaces_value))
                }
            }
            if (errors.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.sync_error_detail)) }
                items(errors.size) { i ->
                    val e = errors[i]
                    val line = lines.firstOrNull { it.lineId == e.lineId }
                    SanovaCard {
                        Text(e.code, style = MaterialTheme.typography.labelMedium, color = SanovaColors.Error)
                        Text(errorText(e.code, e.params ?: emptyMap(), e.message), style = MaterialTheme.typography.bodyMedium)
                        if (line != null) Text(stringResource(R.string.sync_error_line, line.boxCode, lineLocation(type, line)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.sync_error_impact), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(errorFix(e.code), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.receipt_lines_title)) }
            items(lines.size) { i ->
                val l = lines[i]
                BoxRow(code = l.boxCode, productCode = l.productCode, pcs = l.actualPcs, location = lineLocation(type, l),
                    receivedDate = l.receivedDate, note = listOfNotNull(
                        l.errorMessage, l.note,
                        if (type == "RETURN") stringResource(if (l.returnMode == "FULL_BOX") R.string.return_mode_full else R.string.return_mode_loose) else null,
                        if (l.packSize != l.actualPcs && type != "RETURN") stringResource(R.string.line_partial, l.packSize) else null,
                    ).joinToString(" · ").ifEmpty { null })
            }
            if (receipt.source == "LOCAL" && events.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.receipt_device_log)) }
                items(events.size) { i ->
                    val e = events[i]
                    Text("${Fmt.dateTime(e.at)} · ${localEventLabel(e.type)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (confirmCancel) ConfirmDialog(stringResource(R.string.sync_cancel_title), stringResource(R.string.sync_cancel_message),
        stringResource(R.string.sync_cancel_guaranteed), onConfirm = { confirmCancel = false; vm.cancelGuaranteed() }, onDismiss = { confirmCancel = false }, destructive = true)
    if (confirmDelete) ConfirmDialog(stringResource(R.string.draft_delete_title), stringResource(R.string.draft_delete_message), stringResource(R.string.draft_delete),
        onConfirm = { confirmDelete = false; vm.deleteDraft { nav.popBackStack() } }, onDismiss = { confirmDelete = false }, destructive = true)
}

@Composable
fun localEventLabel(type: String): String = stringResource(
    when (type) {
        "CREATED" -> R.string.event_created
        "SAVED_ON_DEVICE" -> R.string.event_saved_on_device
        "REVERTED_TO_DRAFT" -> R.string.event_reverted
        "SENT" -> R.string.event_sent
        "UNKNOWN_RESULT" -> R.string.status_unknown
        "SYNCED" -> R.string.status_synced
        "REJECTED" -> R.string.status_needs_action
        "WAITING_DEPENDENCY" -> R.string.event_waiting_dependency
        "CANCELLED" -> R.string.event_cancelled
        "REPLACEMENT_CREATED" -> R.string.event_replacement
        else -> R.string.event_other
    },
)

@HiltViewModel
class SavedViewModel @Inject constructor(savedState: SavedStateHandle, repo: ReceiptRepository, connectivity: Connectivity) : ViewModel() {
    val localId: String = savedState["localId"] ?: ""
    val receipt = repo.receipt(localId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val online = connectivity.online
}

/** Kết quả lưu: "Đã lưu trên thiết bị, tồn chính thức chưa thay đổi". */
@Composable
fun SavedScreen(nav: NavController, vm: SavedViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val online by vm.online.collectAsState()
    val home = { nav.popBackStack(Routes.HOME, inclusive = false) }
    ScreenScaffold(stringResource(R.string.saved_title), onBack = { home() }, bottomBar = {
        BottomActions(stringResource(R.string.receipt_open_queue), {
            nav.navigate(Routes.SYNC) { popUpTo(Routes.HOME) }
        }, secondaryText = stringResource(R.string.saved_home), onSecondary = { home() })
    }) { padding ->
        PageColumn(padding) {
            item { Banner(BannerKind.SUCCESS, stringResource(R.string.saved_banner_title), stringResource(R.string.saved_banner_message)) }
            r?.let { receipt ->
                item {
                    SanovaCard {
                        KeyValue(stringResource(R.string.receipt_field_number), receipt.localNumber, emphasis = true)
                        KeyValue(stringResource(R.string.receipt_field_type), receiptTypeLabel(receipt.type))
                        KeyValue(stringResource(R.string.receipt_field_total), pcsText(receipt.totalPcs))
                        KeyValue(stringResource(R.string.receipt_field_saved_on_device), Fmt.dateTime(receipt.savedAt))
                        KeyValue(stringResource(R.string.receipt_field_status), stringResource(R.string.status_pending))
                    }
                }
                if (!online) item { OfflineBanner() }
                item {
                    OutlinedButton(onClick = { nav.navigate(Routes.receipt(receipt.localId)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.saved_view_receipt))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- lịch sử phiếu

data class HistoryFilter(
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val type: String? = null,
    val status: String? = null,
    val productId: String? = null,
    val creatorId: String? = null,
) {
    /** Badge đếm số NHÓM điều kiện đang áp dụng, không đếm kết quả. */
    val groups: Int get() = listOf(from != null || to != null, type != null, status != null, productId != null, creatorId != null).count { it }
}

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repo: ReceiptRepository,
    private val catalog: CatalogRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    private val wid = active?.warehouse?.warehouseId ?: ""
    val receipts = repo.receipts(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val online = connectivity.online
    var filter by mutableStateOf(HistoryFilter())
        private set
    var refreshing by mutableStateOf(false)
        private set
    var refreshError by mutableStateOf<String?>(null)
        private set
    private val linesByReceipt = mutableMapOf<String, Set<String>>()

    fun apply(f: HistoryFilter) {
        viewModelScope.launch {
            if (f.productId != null) {
                receipts.value.map { it.localId }.filter { it !in linesByReceipt }.forEach { id ->
                    linesByReceipt[id] = repo.linesNow(id).map { it.productId }.toSet()
                }
            }
            filter = f
        }
    }

    fun refresh() = viewModelScope.launch {
        refreshing = true
        refreshError = when (val r = catalog.pull(wid)) { PullResult.Success -> null; PullResult.Offline -> "OFFLINE"; is PullResult.Failed -> r.code; else -> null }
        refreshing = false
    }

    fun matches(r: ReceiptEntity): Boolean {
        val f = filter
        val d = LocalDate.parse(r.businessDate)
        return (f.from == null || !d.isBefore(f.from)) && (f.to == null || !d.isAfter(f.to)) && (f.type == null || r.type == f.type) &&
            (f.status == null || r.businessStatus == f.status) && (f.creatorId == null || r.creatorId == f.creatorId) &&
            (f.productId == null || linesByReceipt[r.localId]?.contains(f.productId) == true)
    }
}

@Composable
fun HistoryScreen(nav: NavController, active: SessionState.Active, vm: HistoryViewModel = hiltViewModel()) {
    val all by vm.receipts.collectAsState()
    val products by vm.products.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val online by vm.online.collectAsState()
    var showFilter by rememberSaveable { mutableStateOf(false) }
    val scoped = all.filter { it.businessStatus != BusinessStatus.DRAFT.name }
    val shown = scoped.filter { vm.matches(it) }
    ScreenScaffold(stringResource(R.string.nav_history), onBack = null, actions = {
        IconButton(onClick = { vm.refresh() }, enabled = online && !vm.refreshing) { Icon(Icons.Filled.Download, stringResource(R.string.cd_download_data)) }
        IconButton(onClick = { showFilter = true }) {
            BadgedBox(badge = { if (vm.filter.groups > 0) Badge { Text("${vm.filter.groups}") } }) {
                Icon(Icons.Filled.FilterAlt, stringResource(R.string.cd_open_filter))
            }
        }
    }) { padding ->
        PageColumn(padding) {
            item {
                Text(if (active.isTeamLeader) stringResource(R.string.history_scope_tl, active.warehouse.code) else stringResource(R.string.history_scope_nv),
                    style = MaterialTheme.typography.titleSmall)
                DataStamp(cursor?.lastSuccessAt)
            }
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            vm.refreshError?.let { item { Banner(BannerKind.WARNING, stringResource(R.string.refresh_failed), errorText(it)) } }
            if (vm.filter.groups > 0) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.filter_summary, vm.filter.groups, shown.size), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.apply(HistoryFilter()) }) { Text(stringResource(R.string.filter_clear)) }
                }
            }
            when {
                scoped.isEmpty() -> item { EmptyState(Icons.Outlined.Description, stringResource(R.string.history_empty), stringResource(R.string.history_empty_hint)) }
                shown.isEmpty() -> item {
                    EmptyState(Icons.Outlined.SearchOff, stringResource(R.string.history_no_match), null, actionText = stringResource(R.string.filter_clear),
                        onAction = { vm.apply(HistoryFilter()) })
                }
                else -> items(shown.size, key = { shown[it].localId }) { i ->
                    ReceiptCard(shown[i], showCreator = active.isTeamLeader, onClick = { openReceipt(nav, shown[i]) })
                }
            }
        }
    }
    if (showFilter) {
        HistoryFilterSheet(vm.filter, products.map { SelectorOption(it.id, it.canonicalCode) },
            creators = if (active.isTeamLeader) scoped.map { it.creatorId to it.creatorName }.distinct().map { SelectorOption(it.first, it.second) } else emptyList(),
            onApply = { vm.apply(it); showFilter = false }, onDismiss = { showFilter = false })
    }
}

/** Sheet lọc: chỉnh bản nháp; chỉ "Áp dụng" mới đổi kết quả; đóng không tự áp dụng. */
@Composable
fun HistoryFilterSheet(initial: HistoryFilter, products: List<SelectorOption>, creators: List<SelectorOption>, onApply: (HistoryFilter) -> Unit,
    onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var pick by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = Spacing.lg).padding(bottom = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.filter_receipts_title), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                DateInput(stringResource(R.string.filter_from), draft.from, { draft = draft.copy(from = it) }, Modifier.weight(1f), maxDate = draft.to)
                DateInput(stringResource(R.string.filter_to), draft.to, { draft = draft.copy(to = it) }, Modifier.weight(1f), minDate = draft.from)
            }
            Text(stringResource(R.string.filter_type), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FilterChip(draft.type == null, { draft = draft.copy(type = null) }, { Text(stringResource(R.string.common_all)) })
                ReceiptType.entries.forEach { t ->
                    FilterChip(draft.type == t.wire, { draft = draft.copy(type = t.wire) }, { Text(receiptTypeLabel(t.wire)) })
                }
            }
            Text(stringResource(R.string.filter_status), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                FilterChip(draft.status == null, { draft = draft.copy(status = null) }, { Text(stringResource(R.string.common_all)) })
                listOf(BusinessStatus.PENDING_SYNC to R.string.status_pending, BusinessStatus.SYNCED to R.string.status_synced,
                    BusinessStatus.NEEDS_ACTION to R.string.status_needs_action).forEach { (s, label) ->
                    FilterChip(draft.status == s.name, { draft = draft.copy(status = s.name) }, { Text(stringResource(label)) })
                }
            }
            SelectorField(stringResource(R.string.filter_product), products.firstOrNull { it.id == draft.productId }?.title ?: stringResource(R.string.common_all),
                onClick = { pick = "product" })
            if (creators.isNotEmpty()) SelectorField(stringResource(R.string.filter_creator),
                creators.firstOrNull { it.id == draft.creatorId }?.title ?: stringResource(R.string.common_all), onClick = { pick = "creator" })
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                OutlinedButton(onClick = { draft = HistoryFilter() }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.common_reset)) }
                Button(onClick = { onApply(draft) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.common_apply)) }
            }
        }
    }
    when (pick) {
        "product" -> SelectorSheet(stringResource(R.string.filter_product), listOf(SelectorOption("", stringResource(R.string.common_all))) + products,
            draft.productId ?: "", { draft = draft.copy(productId = it.id.ifEmpty { null }); pick = null }, { pick = null })
        "creator" -> SelectorSheet(stringResource(R.string.filter_creator), listOf(SelectorOption("", stringResource(R.string.common_all))) + creators,
            draft.creatorId ?: "", { draft = draft.copy(creatorId = it.id.ifEmpty { null }); pick = null }, { pick = null })
    }
}

@Composable
fun SpacerSmall() = Spacer(Modifier.size(Spacing.sm))
