@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.receipt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.sanova.wms.ui.components.filterValue
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BottomBarSurface
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.FilterField
import com.sanova.wms.ui.components.FilterSheet
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LinkButton
import com.sanova.wms.ui.components.NoResults
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.SanovaCheckbox
import com.sanova.wms.ui.components.SanovaChip
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SecondaryButton
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.StatusBadge
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorFix
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.nav.navigateToTab
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer

fun receiptTypeIcon(type: String): ImageVector = when (type) {
    "INBOUND" -> SanovaIcons.Inbound
    "ISSUE" -> SanovaIcons.Outbound
    "TRANSFER" -> SanovaIcons.Transfer
    else -> SanovaIcons.Return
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

/**
 * Thẻ phiếu (M006, M107, M113): icon nghiệp vụ teal → mã Bold 16, "Nhập kho · 192 PCS" R14, "NV01 · 13/11 · 09:25" R12;
 * badge trạng thái góc trên phải. Có [selected] thì thêm checkbox phía trước (chọn phiếu để đồng bộ). Cao tối thiểu 112 dp.
 */
@Composable
fun ReceiptCard(
    r: ReceiptEntity,
    showCreator: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    onToggle: (() -> Unit)? = null,
) {
    // Ô chọn có vùng chạm 48 dp riêng (hình 24 dp cách mép thẻ 16 như M113); chạm phần còn lại của thẻ để mở chi tiết.
    SanovaCard(modifier.heightIn(min = 112.dp), onClick = onClick,
        contentPadding = PaddingValues(start = if (selected != null) Spacing.xs else Spacing.lg, end = Spacing.lg, top = 10.dp, bottom = Spacing.md)) {
        Row(verticalAlignment = Alignment.Top) {
            if (selected != null) {
                SanovaCheckbox(selected, onCheckedChange = onToggle?.let { t -> { _: Boolean -> t() } }, enabled = onToggle != null,
                    modifier = Modifier.offset(y = (-6).dp))
                Spacer(Modifier.width(Spacing.xs))
            }
            Icon(receiptTypeIcon(r.type), contentDescription = null, tint = SanovaColors.Primary, modifier = Modifier.padding(top = 6.dp).size(24.dp))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(r.serverNumber ?: r.localNumber, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(2.dp))
                Text("${receiptTypeLabel(r.type)} · ${pcsText(r.totalPcs)}", style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                val who = if (showCreator) "${r.creatorName} · " else ""
                Text(who + Fmt.shortDateTime(r.serverReceivedAt ?: r.savedAt ?: r.createdAt), style = MaterialTheme.typography.bodySmall,
                    color = SanovaColors.OnSurfaceVariant)
            }
            Spacer(Modifier.width(Spacing.sm))
            Box(Modifier.padding(top = 2.dp)) { StatusBadge(r.businessStatus, r.transportState) }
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
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    /** Phiếu gốc của bản thay thế (M116 "Phiếu gốc"). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val original = receipt.flatMapLatest { r -> r?.replacesLocalId?.let { repo.receipt(it) } ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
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

/** "Phiếu nhập kho", "Phiếu xuất kho"… (giá trị dòng "Nghiệp vụ" ở M044/M058/M110). */
@Composable
fun receiptKindLabel(type: String): String = stringResource(
    when (type) {
        "INBOUND" -> R.string.receipt_kind_inbound
        "ISSUE" -> R.string.receipt_kind_issue
        "TRANSFER" -> R.string.receipt_kind_transfer
        else -> R.string.receipt_kind_return
    },
)

/**
 * Chi tiết phiếu theo trạng thái: chờ đồng bộ (M044/M058/M078/M093/M109), đã đồng bộ (M045/M059/M079/M094), cần xử lý (M110, và
 * "Chi tiết lỗi đồng bộ" M115 khi mở từ hàng đợi), bản thay thế (M116), chờ xác minh (M119).
 */
@Composable
fun ReceiptDetailScreen(nav: NavController, vm: ReceiptDetailViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    val locations by vm.locations.collectAsState()
    val online by vm.online.collectAsState()
    val original by vm.original.collectAsState()
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var showContent by rememberSaveable { mutableStateOf(false) }
    val receipt = r ?: run {
        ScreenScaffold(stringResource(R.string.receipt_title), onBack = { nav.popBackStack() }) { p ->
            PageColumn(p) { item { NoResults(stringResource(R.string.receipt_not_found), null) } }
        }
        return
    }
    val type = receipt.type
    val errors = parseErrors(receipt.errorsJson)
    val pending = receipt.businessStatus == BusinessStatus.PENDING_SYNC.name
    val unknown = pending && receipt.transportState == TransportState.UNKNOWN_RESULT.name
    val blocked = pending && receipt.transportState == TransportState.BLOCKED.name
    val neverSent = pending && receipt.sentAt == null
    val draft = receipt.businessStatus == BusinessStatus.DRAFT.name && receipt.source == "LOCAL"
    val replacementDraft = draft && (receipt.replacesLocalId != null || receipt.replacesOperationId != null)
    val needs = receipt.businessStatus == BusinessStatus.NEEDS_ACTION.name
    val errorView = needs && receipt.source == "LOCAL" && !showContent
    val number = receipt.serverNumber ?: receipt.localNumber
    val back: () -> Unit = { if (showContent) showContent = false else nav.popBackStack() }
    val toQueue: () -> Unit = { nav.navigateToTab(Routes.SYNC) }
    val title = when {
        unknown -> stringResource(R.string.unknown_title)
        replacementDraft -> stringResource(R.string.replacement_title)
        errorView -> stringResource(R.string.sync_error_title)
        else -> number
    }
    val errorMessage = errors.firstOrNull()?.let { errorText(it.code, it.params ?: emptyMap(), it.message) } ?: stringResource(R.string.receipt_needs_action_message)
    ScreenScaffold(title = title, onBack = back, bottomBar = {
        when {
            replacementDraft -> BottomActions(stringResource(R.string.replacement_edit), { startReceipt(nav, ReceiptType.fromWire(type), receipt.localId) },
                secondaryText = stringResource(R.string.common_back), onSecondary = back)
            draft -> BottomActions(stringResource(R.string.receipt_continue_edit), { startReceipt(nav, ReceiptType.fromWire(type), receipt.localId) },
                secondaryText = stringResource(R.string.draft_delete), onSecondary = { confirmDelete = true })
            unknown -> BottomActions(stringResource(R.string.sync_verify), { vm.verify() }, primaryEnabled = online, loading = vm.busy,
                secondaryText = stringResource(R.string.sync_back_to_queue), onSecondary = toQueue)
            blocked -> BottomActions(stringResource(R.string.sync_cancel_guaranteed), { confirmCancel = true }, primaryEnabled = online, loading = vm.busy)
            errorView -> if (receipt.replacedByLocalId != null) BottomActions(stringResource(R.string.receipt_view_replacement),
                { nav.navigate(Routes.receipt(receipt.replacedByLocalId)) }, secondaryText = stringResource(R.string.sync_back_to_queue), onSecondary = toQueue)
            else BottomActions(stringResource(R.string.receipt_create_replacement), { vm.replacement { id -> nav.navigate(Routes.receipt(id)) } },
                secondaryText = stringResource(R.string.sync_back_to_queue), onSecondary = toQueue)
            receipt.businessStatus == BusinessStatus.SYNCED.name -> Unit
            else -> BottomBarSurface { SecondaryButton(stringResource(R.string.common_back), back, Modifier.fillMaxWidth()) }
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                when {
                    replacementDraft -> Banner(BannerKind.WARNING, stringResource(R.string.replacement_banner_title), stringResource(R.string.replacement_banner_message))
                    draft -> Banner(BannerKind.INFO, stringResource(R.string.status_draft), stringResource(R.string.receipt_draft_message), icon = SanovaIcons.Save)
                    unknown -> Banner(BannerKind.INFO, stringResource(R.string.unknown_banner_title), stringResource(R.string.unknown_banner_message))
                    blocked -> Banner(BannerKind.WARNING, stringResource(R.string.status_blocked), errorText(receipt.lastTransportError))
                    pending -> Banner(BannerKind.INFO, stringResource(R.string.status_pending),
                        if (receipt.transportState == TransportState.RETRY_WAIT.name && receipt.lastTransportError != null) errorText(receipt.lastTransportError)
                        else stringResource(R.string.receipt_pending_message), icon = SanovaIcons.Save)
                    receipt.businessStatus == BusinessStatus.SYNCED.name -> Banner(BannerKind.SUCCESS, stringResource(R.string.status_synced),
                        stringResource(R.string.receipt_synced_message, Fmt.time(receipt.committedAt)))
                    else -> Banner(BannerKind.WARNING, stringResource(R.string.receipt_needs_action_title), errorMessage)
                }
            }
            if (receipt.cacheRefreshFailed && receipt.businessStatus == BusinessStatus.SYNCED.name) item {
                Banner(BannerKind.INFO, stringResource(R.string.sync_cache_refresh_failed))
            }
            vm.message?.let { m -> item { Banner(BannerKind.INFO, stringResource(R.string.sync_action_result), errorText(m, fallback = m)) } }
            when {
                replacementDraft -> item {
                    InfoCard {
                        KeyValue(stringResource(R.string.replacement_original), original?.let { it.serverNumber ?: it.localNumber } ?: "—")
                        KeyValue(stringResource(R.string.replacement_reason), receipt.reason.ifBlank { "—" })
                        KeyValue(stringResource(R.string.receipt_field_status), stringResource(R.string.status_draft_plural))
                    }
                }
                unknown -> {
                    item {
                        InfoCard {
                            KeyValue(stringResource(R.string.receipt_field_number), number)
                            KeyValue(stringResource(R.string.unknown_last_sent), Fmt.dateTime(receipt.sentAt))
                            KeyValue(stringResource(R.string.unknown_stock), stringResource(R.string.unknown_stock_value))
                        }
                    }
                    item { Text(stringResource(R.string.unknown_note), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant) }
                    // Hủy chắc chắn là thao tác nghiệp vụ cần giữ (mockup không vẽ): để dạng liên kết, không thêm nút.
                    item { LinkButton(stringResource(R.string.sync_cancel_link), { confirmCancel = true }, enabled = online && !vm.busy) }
                }
                errorView -> {
                    item {
                        InfoCard {
                            KeyValue(stringResource(R.string.receipt_field_number), number)
                            receipt.departmentId?.let { id ->
                                KeyValue(stringResource(if (type == "RETURN") R.string.field_department_return else R.string.field_department_receive),
                                    departments.firstOrNull { it.id == id }?.name ?: "—")
                            }
                            KeyValue(stringResource(R.string.sync_server_checked), Fmt.dateTime(receipt.serverReceivedAt ?: receipt.updatedAt))
                        }
                    }
                    item { SectionTitle(stringResource(R.string.sync_fix_title)) }
                    item {
                        Text(errors.map { errorFix(it.code) }.distinct().ifEmpty { listOf(errorFix(null)) }.joinToString("\n"),
                            style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                    }
                    item { SecondaryButton(stringResource(R.string.sync_view_content), { showContent = true }, Modifier.fillMaxWidth()) }
                }
                else -> {
                    item {
                        InfoCard {
                            KeyValue(stringResource(R.string.receipt_field_type), receiptKindLabel(type))
                            KeyValue(stringResource(R.string.receipt_field_creator), receipt.creatorName)
                            KeyValue(stringResource(R.string.receipt_field_saved_device), Fmt.dateTime(receipt.savedAt))
                            KeyValue(stringResource(R.string.receipt_field_synced_ok), receipt.committedAt?.let { Fmt.dateTime(it) } ?: stringResource(R.string.receipt_not_synced))
                            val label: (String?, String?) -> String = { id, code -> locations.firstOrNull { it.id == id }?.let { "${it.shelfCode} / ${it.tierName}" } ?: code ?: "—" }
                            when (type) {
                                "INBOUND" -> KeyValue(stringResource(R.string.inbound_field_location), lines.map { label(it.destLocationId, it.destLocationCode) }.distinct().joinToString(", ").ifEmpty { "—" })
                                "ISSUE" -> {
                                    KeyValue(stringResource(R.string.field_department_receive), departments.firstOrNull { it.id == receipt.departmentId }?.name ?: "—")
                                    KeyValue(stringResource(R.string.receipt_field_source), lines.map { label(it.sourceLocationId, it.sourceLocationCode) }.distinct().joinToString(", ").ifEmpty { "—" })
                                }
                                "TRANSFER" -> {
                                    KeyValue(stringResource(R.string.receipt_field_source), lines.map { label(it.sourceLocationId, it.sourceLocationCode) }.distinct().joinToString(", ").ifEmpty { "—" })
                                    KeyValue(stringResource(R.string.receipt_field_dest), lines.map { label(it.destLocationId, it.destLocationCode) }.distinct().joinToString(", ").ifEmpty { "—" })
                                }
                                else -> {
                                    KeyValue(stringResource(R.string.field_department_return), departments.firstOrNull { it.id == receipt.departmentId }?.name ?: "—")
                                    KeyValue(stringResource(R.string.inbound_field_location), lines.map { label(it.destLocationId, it.destLocationCode) }.distinct().joinToString(", ").ifEmpty { "—" })
                                }
                            }
                            KeyValue(stringResource(R.string.receipt_field_total), pcsText(lines.sumOf { it.actualPcs }))
                        }
                    }
                    // Phiếu chưa gửi vẫn sửa được (nghiệp vụ có sẵn): liên kết thay cho nút ngoài mockup.
                    if (neverSent && receipt.source == "LOCAL") item {
                        LinkButton(stringResource(R.string.receipt_revert_link), { vm.revert { ok -> if (ok) startReceipt(nav, ReceiptType.fromWire(type), receipt.localId) } })
                    }
                    item { SectionTitle(stringResource(R.string.receipt_lines_title)) }
                    items(lines.size) { i ->
                        val l = lines[i]
                        val loc = if (type == "ISSUE" || type == "TRANSFER") l.sourceLocationId to l.sourceLocationCode else l.destLocationId to l.destLocationCode
                        BoxRow(code = l.boxCode, productCode = l.productCode, pcs = l.actualPcs,
                            location = locations.firstOrNull { it.id == loc.first }?.let { "${it.shelfCode} / ${it.tierName}" } ?: loc.second,
                            receivedDate = if (type == "INBOUND") null else l.receivedDate, shelvedDate = if (type == "INBOUND") null else l.shelvedDate,
                            note = listOfNotNull(l.errorMessage, l.note).joinToString(" · ").ifEmpty { null },
                            // Chạm box để xem chi tiết box (M104); dòng hoàn mở box gốc đã xuất.
                            onClick = (l.boxId ?: l.sourceBoxId)?.let { id -> { nav.navigate(Routes.box(id)) } })
                    }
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
class SavedViewModel @Inject constructor(
    savedState: SavedStateHandle,
    repo: ReceiptRepository,
    catalog: CatalogRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    val localId: String = savedState["localId"] ?: ""
    val receipt = repo.receipt(localId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val cursor = catalog.cursor(session.active?.warehouse?.warehouseId ?: "").stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val creator = session.active?.account?.let { "${it.employeeCode} · ${it.displayName}" } ?: ""
    val online = connectivity.online
}

/**
 * M043 (cũng là M057, M077, M091/M092): banner "Phiếu đã lưu trên thiết bị", thẻ thông tin phiếu, banner ngoại tuyến khi mất mạng,
 * nút "Xem phiếu vừa lưu"; dưới cùng "Về trang chủ" + "Mở hàng đợi".
 */
@Composable
fun SavedScreen(nav: NavController, vm: SavedViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val online by vm.online.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val home = { nav.popBackStack(Routes.HOME, inclusive = false) }
    ScreenScaffold(stringResource(R.string.saved_title), onBack = { home() }, bottomBar = {
        BottomActions(stringResource(R.string.receipt_open_queue), {
            nav.navigateToTab(Routes.SYNC)
        }, secondaryText = stringResource(R.string.saved_home), onSecondary = { home() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item { Banner(BannerKind.SUCCESS, stringResource(R.string.saved_banner_title), stringResource(R.string.saved_banner_message)) }
            r?.let { receipt ->
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.receipt_field_number), receipt.localNumber)
                        KeyValue(stringResource(R.string.receipt_field_type), receiptTypeLabel(receipt.type))
                        KeyValue(stringResource(R.string.saved_field_quantity), pcsText(receipt.totalPcs))
                        KeyValue(stringResource(R.string.receipt_field_saved_on_device), Fmt.dateTime(receipt.savedAt))
                        KeyValue(stringResource(R.string.receipt_field_status), stringResource(R.string.status_pending))
                    }
                }
                if (!online) item {
                    Banner(BannerKind.WARNING, stringResource(R.string.saved_offline_title),
                        cursor?.lastSuccessAt?.let { stringResource(R.string.saved_offline_message, Fmt.dateTime(it)) })
                }
                item { SecondaryButton(stringResource(R.string.saved_view_receipt), { nav.navigate(Routes.receipt(receipt.localId)) }, Modifier.fillMaxWidth()) }
            }
        }
    }
}

/** M008: "Đã lưu nháp" — banner "Bản nháp đã được giữ", thẻ Mã bản nháp / Người lập / Tồn chính thức; nút "Mở bản nháp". */
@Composable
fun DraftSavedScreen(nav: NavController, vm: SavedViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val home = { nav.popBackStack(Routes.HOME, inclusive = false) }
    ScreenScaffold(stringResource(R.string.draft_saved_title), onBack = { home() }, bottomBar = {
        r?.let { receipt ->
            BottomActions(stringResource(R.string.draft_open), {
                home()
                startReceipt(nav, ReceiptType.fromWire(receipt.type), receipt.localId)
            })
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                Banner(BannerKind.SUCCESS, stringResource(R.string.draft_saved_banner_title), stringResource(R.string.draft_saved_banner_message),
                    icon = SanovaIcons.Save)
            }
            r?.let { receipt ->
                item {
                    InfoCard {
                        KeyValue(stringResource(R.string.draft_saved_number), receipt.localNumber)
                        KeyValue(stringResource(R.string.receipt_field_creator), vm.creator)
                        KeyValue(stringResource(R.string.draft_saved_stock), stringResource(R.string.draft_saved_stock_value))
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
        val type = f.type.filterValue()
        val status = f.status.filterValue()
        val creator = f.creatorId.filterValue()
        val product = f.productId.filterValue()
        return (f.from == null || !d.isBefore(f.from)) && (f.to == null || !d.isAfter(f.to)) && (type == null || r.type == type) &&
            (status == null || r.businessStatus == status) && (creator == null || r.creatorId == creator) &&
            (product == null || linesByReceipt[r.localId]?.contains(product) == true)
    }
}

/**
 * M107/M108: mốc dữ liệu, Từ ngày | Đến ngày, chip "Tất cả" / "Nghiệp vụ" / "Trạng thái" (mở bộ lọc D06/D07), dòng phạm vi,
 * danh sách thẻ phiếu; rỗng: "Chưa có phiếu trong phạm vi được cấp."
 */
@Composable
fun HistoryScreen(nav: NavController, active: SessionState.Active, vm: HistoryViewModel = hiltViewModel()) {
    val all by vm.receipts.collectAsState()
    val products by vm.products.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var showFilter by rememberSaveable { mutableStateOf(false) }
    val scoped = all.filter { it.businessStatus != BusinessStatus.DRAFT.name }
    val shown = scoped.filter { vm.matches(it) }
    val f = vm.filter
    val noExtra = f.type == null && f.status == null && f.productId == null && f.creatorId == null
    ScreenScaffold(stringResource(R.string.history_title), onBack = null, actions = {
        TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { nav.navigate(Routes.LOADING_DATA) }, iconSize = 28.dp)
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            item { DataStamp(cursor?.lastSuccessAt) }
            item {
                Row(Modifier.padding(top = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    DateInput(stringResource(R.string.filter_from), f.from, { vm.apply(f.copy(from = it)) }, Modifier.weight(1f), required = true, maxDate = f.to)
                    DateInput(stringResource(R.string.filter_to), f.to, { vm.apply(f.copy(to = it)) }, Modifier.weight(1f), required = true, minDate = f.from)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    SanovaChip(stringResource(R.string.common_all), noExtra, { vm.apply(f.copy(type = null, status = null, productId = null, creatorId = null)) })
                    // Một nút mở bảng lọc (sản phẩm, nghiệp vụ, người tạo, trạng thái); nút "Trạng thái" cũ mở cùng bảng nên đã bỏ.
                    SanovaChip(stringResource(R.string.filter_type), !noExtra, { showFilter = true })
                }
            }
            item {
                Text(if (active.isTeamLeader) stringResource(R.string.history_scope_tl, active.warehouse.code) else stringResource(R.string.history_scope_nv),
                    style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
            }
            if (shown.isEmpty()) item {
                NoResults(stringResource(R.string.history_empty), stringResource(R.string.history_empty_hint), Modifier.padding(top = Spacing.lg))
            } else items(shown.size, key = { shown[it].localId }) { i ->
                ReceiptCard(shown[i], showCreator = true, onClick = { openReceipt(nav, shown[i]) })
            }
        }
    }
    if (showFilter) {
        FilterSheet(
            title = stringResource(R.string.filter_receipts_title),
            fields = listOfNotNull(
                FilterField("product", SanovaIcons.Box, stringResource(R.string.filter_product), products.map { SelectorOption(it.id, it.canonicalCode) }),
                FilterField("type", SanovaIcons.Calendar, stringResource(R.string.filter_type), ReceiptType.entries.map { SelectorOption(it.wire, receiptTypeLabel(it.wire)) }),
                if (active.isTeamLeader) FilterField("creator", SanovaIcons.Calendar, stringResource(R.string.filter_creator),
                    scoped.map { it.creatorId to it.creatorName }.distinct().map { SelectorOption(it.first, it.second) }) else null,
                FilterField("status", SanovaIcons.Box, stringResource(R.string.filter_status), listOf(
                    SelectorOption(BusinessStatus.PENDING_SYNC.name, stringResource(R.string.status_pending)),
                    SelectorOption(BusinessStatus.SYNCED.name, stringResource(R.string.status_synced)),
                    SelectorOption(BusinessStatus.NEEDS_ACTION.name, stringResource(R.string.status_needs_action))), fieldWidth = 125.dp),
            ),
            values = mapOf("product" to f.productId, "type" to f.type, "creator" to f.creatorId, "status" to f.status),
            onApply = { v -> vm.apply(f.copy(productId = v["product"], type = v["type"], creatorId = v["creator"], status = v["status"])); showFilter = false },
            onDismiss = { showFilter = false },
        )
    }
}
