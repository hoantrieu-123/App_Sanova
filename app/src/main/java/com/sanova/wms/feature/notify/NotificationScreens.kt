package com.sanova.wms.feature.notify

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.NotificationEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.EventDto
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.net.apiCall
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.Cached
import com.sanova.wms.core.data.repo.NotificationRepository
import com.sanova.wms.core.data.repo.OnlineRepository
import com.sanova.wms.core.data.repo.PullResult
import com.sanova.wms.core.data.repo.parseInstant
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.data.session.SessionState
import com.sanova.wms.feature.receipt.receiptTypeIcon
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.ui.components.allChip
import com.sanova.wms.ui.components.filterValue
import com.sanova.wms.ui.components.FILTER_ALL
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.FilterField
import com.sanova.wms.ui.components.FilterIconButton
import com.sanova.wms.ui.components.FilterSheet
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.RemovableChip
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SegmentChip
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.TopBarTextAction
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val repo: NotificationRepository,
    private val db: SanovaDatabase,
    private val api: SanovaApi,
    private val catalog: CatalogRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val aid = active?.account?.id ?: ""
    val wid = active?.warehouse?.warehouseId ?: ""
    val items = repo.observe(aid, wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingLocal = db.receipts().pending(aid, wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val online = connectivity.online
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var lastLoadedAt by mutableStateOf<Long?>(null)
        private set
    var openError by mutableStateOf<String?>(null)

    fun refresh() = viewModelScope.launch {
        loading = true
        error = when (val r = repo.refresh(wid)) { PullResult.Success -> null.also { lastLoadedAt = System.currentTimeMillis() }; PullResult.Offline -> "OFFLINE"; is PullResult.Failed -> r.code; else -> null }
        loading = false
    }

    fun markAll() = viewModelScope.launch { repo.markAllRead(wid, items.value.maxOfOrNull { it.changeSeq } ?: 0) }

    /** Mở sự kiện: kiểm tra quyền ở máy chủ; không cấp quyền rộng hơn vì có link. */
    fun open(n: NotificationEntity, go: (String) -> Unit) = viewModelScope.launch {
        if (n.readAt == null) repo.markRead(listOf(n.eventId))
        db.receipts().byServerId(aid, n.receiptId)?.let { go(Routes.receipt(it.localId)); return@launch }
        when (val r = apiCall { api.receipt(n.receiptId) }) {
            is ApiResult.Ok -> {
                catalog.mergeServerReceipt(aid, r.value)
                db.receipts().byServerId(aid, n.receiptId)?.let { go(Routes.receipt(it.localId)) } ?: go(Routes.timeline(n.receiptId))
            }
            is ApiResult.Http -> openError = r.problem?.code ?: "HTTP_${r.status}"
            else -> go(Routes.timeline(n.receiptId))
        }
    }
}

/** Một dòng trong danh sách thông báo: sự kiện từ máy chủ hoặc phiếu chờ đồng bộ chỉ có trên máy (M015). */
private class NotifRow(val key: String, val at: Long, val server: NotificationEntity? = null, val local: ReceiptEntity? = null)

/** M014–M018: phạm vi + thời điểm cập nhật, chip "Tất cả" / "Chưa đọc (n)", nút bộ lọc, thẻ thông báo nhóm theo ngày. */
@Composable
fun NotificationsScreen(nav: NavController, active: SessionState.Active, vm: NotificationsViewModel = hiltViewModel()) {
    val items by vm.items.collectAsState()
    val pendingLocal by vm.pendingLocal.collectAsState()
    val online by vm.online.collectAsState()
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var statusFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var creatorFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (online) vm.refresh() }

    val typeSel = typeFilter.filterValue()
    val statusSel = statusFilter.filterValue()
    val creatorSel = creatorFilter.filterValue()
    val showLocal = !active.isTeamLeader && statusSel == null && creatorSel == null
    val server = items.filter { n ->
        (!unreadOnly || n.readAt == null) && (typeSel == null || n.receiptType == typeSel) &&
            (statusSel == null || n.eventType == statusSel) && (creatorSel == null || n.creatorId == creatorSel)
    }
    val local = if (showLocal) pendingLocal.filter { typeSel == null || it.type == typeSel } else emptyList()
    val rows = (server.map { NotifRow(it.eventId, it.serverAt, server = it) } +
        local.map { NotifRow(it.localId, it.savedAt ?: it.createdAt, local = it) }).sortedByDescending { it.at }
    val unread = items.count { it.readAt == null } + if (!active.isTeamLeader) pendingLocal.size else 0
    val creators = items.distinctBy { it.creatorId }.map { SelectorOption(it.creatorId, it.creatorName) }
    val typeLabel = typeFilter?.let { if (it == FILTER_ALL) allChip(R.string.filter_type) else receiptTypeLabel(it) }
    val statusLabel = statusFilter?.let { if (it == FILTER_ALL) allChip(R.string.filter_status) else eventStatusLabel(it) }
    val creatorLabel = creatorFilter?.let { id -> if (id == FILTER_ALL) allChip(R.string.filter_creator) else creators.firstOrNull { it.id == id }?.title ?: id }

    ScreenScaffold(stringResource(R.string.notifications_title), onBack = { nav.popBackStack() }, actions = {
        TopBarTextAction(stringResource(R.string.notifications_read_all), onClick = { vm.markAll() }, enabled = items.any { it.readAt == null })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            item {
                Text(if (active.isTeamLeader) stringResource(R.string.notifications_scope_tl, active.warehouse.code)
                else stringResource(R.string.notifications_scope_nv, active.account.employeeCode, active.account.displayName),
                    style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface)
                val updatedAt = vm.lastLoadedAt ?: items.maxOfOrNull { it.serverAt }
                if (updatedAt != null) {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(stringResource(R.string.notifications_updated_at, Fmt.dateTime(updatedAt)), style = MaterialTheme.typography.bodySmall,
                        color = SanovaColors.OnSurfaceVariant)
                }
            }
            if (!online) item {
                val at = vm.lastLoadedAt ?: items.maxOfOrNull { it.serverAt }
                Banner(BannerKind.OFFLINE, stringResource(R.string.offline_title),
                    at?.let { stringResource(R.string.offline_loaded_message, Fmt.dateTime(it)) } ?: stringResource(R.string.offline_message),
                    Modifier.padding(top = Spacing.sm))
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    SegmentChip(stringResource(R.string.common_all), !unreadOnly, { unreadOnly = false })
                    Spacer(Modifier.width(Spacing.sm))
                    SegmentChip(stringResource(R.string.notifications_unread, unread), unreadOnly, { unreadOnly = true })
                    Spacer(Modifier.weight(1f))
                    FilterIconButton(listOfNotNull(typeFilter, statusFilter, creatorFilter).size, { showFilter = true })
                }
            }
            val chips = listOfNotNull(
                typeLabel?.let { it to { typeFilter = null } },
                statusLabel?.let { it to { statusFilter = null } },
                creatorLabel?.let { it to { creatorFilter = null } },
            )
            if (chips.isNotEmpty()) item {
                FlowRow(Modifier.padding(top = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    chips.forEach { (label, remove) -> RemovableChip(label, onRemove = remove) }
                }
            }
            vm.openError?.let { item { Banner(BannerKind.ERROR, errorText(it)) } }
            when {
                vm.loading && items.isEmpty() && rows.isEmpty() -> item { LoadingBlock(stringResource(R.string.loading_list), Modifier.padding(top = Spacing.sm)) }
                vm.error != null && items.isEmpty() && rows.isEmpty() -> item {
                    EmptyState(SanovaIcons.Refresh, stringResource(R.string.notifications_load_failed), stringResource(R.string.notifications_load_failed_hint),
                        Modifier.padding(top = Spacing.xxl))
                }
                rows.isEmpty() -> item {
                    if (unreadOnly) EmptyState(SanovaIcons.Bell, stringResource(R.string.notifications_empty_unread), stringResource(R.string.notifications_empty_unread_hint),
                        Modifier.padding(top = Spacing.xxl), actionText = stringResource(R.string.notifications_view_all), onAction = { unreadOnly = false })
                    else EmptyState(SanovaIcons.Bell, stringResource(R.string.notifications_empty), null, Modifier.padding(top = Spacing.xxl))
                }
            }
            val groups = rows.groupBy { Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() }
            groups.forEach { (day, list) ->
                item {
                    Text(dayLabel(day), style = MaterialTheme.typography.labelLarge, color = SanovaColors.OnSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.xs))
                }
                items(list.size, key = { list[it].key }) { i ->
                    val row = list[i]
                    val n = row.server
                    val r = row.local
                    if (n != null) {
                        NotificationCard(
                            code = n.receiptNumber, type = n.receiptType, message = eventSummary(n),
                            creator = if (active.isTeamLeader) n.creatorName else null, deviceOnly = false,
                            time = Fmt.time(n.serverAt), unread = n.readAt == null,
                        ) { vm.open(n) { nav.navigate(it) } }
                    } else if (r != null) {
                        NotificationCard(
                            code = r.localNumber, type = r.type, message = stringResource(R.string.notifications_local_summary),
                            creator = null, deviceOnly = true, time = Fmt.time(r.savedAt ?: r.createdAt), unread = true,
                        ) { nav.navigate(Routes.receipt(r.localId)) }
                    }
                }
            }
        }
    }
    if (showFilter) {
        FilterSheet(
            title = stringResource(R.string.filter_receipts_title),
            fields = listOfNotNull(
                FilterField("type", SanovaIcons.Calendar, stringResource(R.string.filter_type),
                    listOf("INBOUND", "ISSUE", "TRANSFER", "RETURN").map { SelectorOption(it, receiptTypeLabel(it)) }),
                if (active.isTeamLeader) FilterField("creator", SanovaIcons.Calendar, stringResource(R.string.filter_creator), creators) else null,
                FilterField("status", SanovaIcons.Box, stringResource(R.string.filter_status),
                    listOf("SYNCED", "REJECTED", "CANCELLED").map { SelectorOption(it, eventStatusLabel(it)) }, fieldWidth = 125.dp),
            ),
            values = mapOf("type" to typeFilter, "creator" to creatorFilter, "status" to statusFilter),
            onApply = { v -> typeFilter = v["type"]; creatorFilter = v["creator"]; statusFilter = v["status"]; showFilter = false },
            onDismiss = { showFilter = false },
        )
    }
}

@Composable
private fun eventStatusLabel(eventType: String): String = stringResource(
    when (eventType) {
        "SYNCED" -> R.string.status_synced
        "REJECTED" -> R.string.status_needs_action
        "CANCELLED" -> R.string.event_cancelled
        else -> R.string.event_other
    },
)

private val DayMonth = DateTimeFormatter.ofPattern("dd/MM")

@Composable
private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.day_today, day.format(DayMonth))
        today.minusDays(1) -> stringResource(R.string.day_yesterday, day.format(DayMonth))
        else -> Fmt.date(day)
    }
}

/**
 * Thẻ thông báo (M014/M018): icon nghiệp vụ 20 dp – mã phiếu (Bold khi chưa đọc) – loại phiếu R12 bên phải; nội dung R14;
 * [creator] cho trưởng nhóm; giờ R12 và "• Chưa đọc" (Bold 12) hoặc "Đã đọc" (R12).
 */
@Composable
private fun NotificationCard(code: String, type: String, message: String, creator: String?, deviceOnly: Boolean, time: String, unread: Boolean,
    onClick: () -> Unit) {
    SanovaCard(onClick = onClick, contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(receiptTypeIcon(type), contentDescription = null, tint = SanovaColors.OnSurface, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.md))
            Text(code, style = if (unread) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge, color = SanovaColors.OnSurface,
                modifier = Modifier.weight(1f))
            Text(receiptTypeLabel(type), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurface)
        if (creator != null) {
            Spacer(Modifier.height(Spacing.sm))
            Text(stringResource(R.string.notifications_creator, creator), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
        }
        if (deviceOnly) {
            Spacer(Modifier.height(Spacing.sm))
            Text(stringResource(R.string.notifications_device_only), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(time, style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant, modifier = Modifier.weight(1f))
            if (unread) {
                Box(Modifier.size(6.dp).background(SanovaColors.OnSurface, CircleShape))
                Spacer(Modifier.width(Spacing.lg))
                Text(stringResource(R.string.notifications_unread_label), style = MaterialTheme.typography.labelMedium, color = SanovaColors.OnSurface)
            } else {
                Text(stringResource(R.string.notifications_read_label), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
            }
        }
    }
}

@Composable
private fun eventSummary(n: NotificationEntity): String = when (n.eventType) {
    "SAVED_ON_DEVICE" -> stringResource(R.string.event_saved_on_device_reported, Fmt.time(n.clientReportedAt))
    "SYNCED" -> stringResource(R.string.event_synced_summary, pcsText(n.totalPcs))
    "REJECTED" -> stringResource(R.string.status_needs_action) + " · " + errorText(n.summaryCode, fallback = n.summary)
    "CANCELLED" -> stringResource(R.string.event_cancelled)
    else -> n.summary
}

@HiltViewModel
class TimelineViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val online: OnlineRepository,
    private val db: SanovaDatabase,
    session: SessionManager,
) : ViewModel() {
    val receiptId: String = savedState["serverReceiptId"] ?: ""
    private val aid = session.active?.account?.id ?: ""
    var data by mutableStateOf<Cached<List<EventDto>>?>(null)
        private set

    /** Bản phiếu đã có trên máy (để mở chi tiết bằng nút "Xem phiếu"). */
    var localId by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            data = online.receiptEvents(receiptId)
            localId = db.receipts().byServerId(aid, receiptId)?.localId
        }
    }
}

/** Một mốc trên dòng thời gian M019. */
private class TimelineEntry(val at: Long, val icon: ImageVector, val iconTint: Color, val title: String, val detail: String)

/** M019: thông tin phiếu hiện tại + lịch sử cập nhật (dòng thời gian có icon); nút "Xem phiếu" khi phiếu đã có trên máy. */
@Composable
fun ReceiptTimelineScreen(nav: NavController, vm: TimelineViewModel = hiltViewModel()) {
    val d = vm.data
    val localId = vm.localId
    ScreenScaffold(stringResource(R.string.timeline_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (localId != null) BottomActions(stringResource(R.string.timeline_view_receipt), onPrimary = { nav.navigate(Routes.receipt(localId)) })
    }) { padding ->
        PageColumn(padding) {
            when {
                d == null -> item { LoadingBlock(stringResource(R.string.loading_list)) }
                d.value == null -> item {
                    EmptyState(SanovaIcons.Refresh, stringResource(R.string.timeline_unavailable), errorText(d.error), Modifier.padding(top = Spacing.xxl))
                }
                else -> {
                    val events = d.value
                    val last = events.maxByOrNull { it.statusVersion }
                    if (d.fromCache) item { OfflineBanner(savedAt = d.savedAt) }
                    last?.let { e ->
                        item { SectionTitle(stringResource(R.string.timeline_current)) }
                        item {
                            SanovaCard {
                                Text(e.receiptNumber, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                                Spacer(Modifier.height(Spacing.xs))
                                KeyValue(stringResource(R.string.receipt_field_type), receiptTypeLabel(e.receiptType))
                                KeyValue(stringResource(R.string.receipt_field_creator), e.creatorName)
                                KeyValue(stringResource(R.string.timeline_quantity), pcsText(e.totalPcs))
                                KeyValue(stringResource(R.string.timeline_current_status), stringResource(when (e.eventType) {
                                    "SYNCED" -> R.string.status_synced
                                    "REJECTED", "CANCELLED" -> R.string.status_needs_action
                                    else -> R.string.status_pending
                                }))
                            }
                        }
                    }
                    item { SectionTitle(stringResource(R.string.timeline_history), Modifier.padding(top = Spacing.sm)) }
                    item {
                        val entries = events.sortedByDescending { it.statusVersion }.flatMap { e -> timelineEntries(e) }
                        Column { entries.forEachIndexed { i, entry -> TimelineItem(entry, last = i == entries.lastIndex) } }
                    }
                }
            }
        }
    }
}

/** Sự kiện máy chủ → mốc hiển thị; "lưu trên máy" tách thành "Đã gửi phiếu" (máy chủ nhận) và "Đã lưu trên máy" (máy báo lưu). */
@Composable
private fun timelineEntries(e: EventDto): List<TimelineEntry> {
    val serverAt = parseInstant(e.serverAt) ?: 0L
    val muted = SanovaColors.OnSurfaceVariant
    return when (e.eventType) {
        "REJECTED" -> listOf(TimelineEntry(serverAt, SanovaIcons.Warning, SanovaColors.Error, stringResource(R.string.timeline_event_rejected),
            errorText(e.summaryCode, fallback = e.summary)))
        "SYNCED" -> listOf(TimelineEntry(serverAt, SanovaIcons.CheckCircle, muted, stringResource(R.string.status_synced), e.creatorName))
        "CANCELLED" -> listOf(TimelineEntry(serverAt, SanovaIcons.Close, muted, stringResource(R.string.event_cancelled), e.creatorName))
        "SAVED_ON_DEVICE" -> listOfNotNull(
            TimelineEntry(serverAt, SanovaIcons.Sync, muted, stringResource(R.string.timeline_event_sent), e.creatorName),
            e.clientReportedAt?.let { parseInstant(it) }?.let {
                TimelineEntry(it, SanovaIcons.Save, muted, stringResource(R.string.timeline_event_saved), e.creatorName)
            },
        )
        else -> listOf(TimelineEntry(serverAt, SanovaIcons.Sync, muted, e.summary.ifBlank { e.eventType }, e.creatorName))
    }
}

@Composable
private fun TimelineItem(entry: TimelineEntry, last: Boolean) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.width(28.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(entry.icon, contentDescription = null, tint = entry.iconTint, modifier = Modifier.size(20.dp))
            if (!last) {
                Spacer(Modifier.height(Spacing.xs))
                Box(Modifier.width(1.5.dp).weight(1f).background(SanovaColors.OutlineVariant))
                Spacer(Modifier.height(Spacing.xs))
            }
        }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else Spacing.xl)) {
            Text("${Fmt.time(entry.at)} · ${Instant.ofEpochMilli(entry.at).atZone(ZoneId.systemDefault()).format(DayMonth)}",
                style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
            Spacer(Modifier.height(Spacing.xs))
            Text(entry.title, style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface)
            if (entry.detail.isNotBlank()) Text(entry.detail, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
        }
    }
}
