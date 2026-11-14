package com.sanova.wms.feature.notify

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.sanova.wms.core.data.db.NotificationEntity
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
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.feature.receipt.receiptTypeLabel
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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

@Composable
fun NotificationsScreen(nav: NavController, active: SessionState.Active, vm: NotificationsViewModel = hiltViewModel()) {
    val items by vm.items.collectAsState()
    val pendingLocal by vm.pendingLocal.collectAsState()
    val online by vm.online.collectAsState()
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (online) vm.refresh() }
    val shown = items.filter { (!unreadOnly || it.readAt == null) && (typeFilter == null || it.receiptType == typeFilter) }
    val unread = items.count { it.readAt == null }
    ScreenScaffold(stringResource(R.string.notifications_title), onBack = { nav.popBackStack() }, actions = {
        TextButton(onClick = { vm.markAll() }, enabled = unread > 0) { Text(stringResource(R.string.notifications_read_all)) }
    }) { padding ->
        PageColumn(padding) {
            item {
                Text(if (active.isTeamLeader) stringResource(R.string.notifications_scope_tl, active.warehouse.code)
                else stringResource(R.string.notifications_scope_nv, active.account.employeeCode, active.account.displayName), style = MaterialTheme.typography.titleSmall)
                DataStamp(vm.lastLoadedAt ?: items.maxOfOrNull { it.serverAt })
            }
            if (!online) item { OfflineBanner() }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    FilterChip(!unreadOnly, { unreadOnly = false }, { Text(stringResource(R.string.common_all)) })
                    FilterChip(unreadOnly, { unreadOnly = true }, { Text(stringResource(R.string.notifications_unread, unread)) })
                    FilterChip(typeFilter != null, { typeFilter = when (typeFilter) { null -> "INBOUND"; "INBOUND" -> "ISSUE"; "ISSUE" -> "TRANSFER"; "TRANSFER" -> "RETURN"; else -> null } },
                        { Text(typeFilter?.let { receiptTypeLabel(it) } ?: stringResource(R.string.filter_type)) })
                }
            }
            vm.openError?.let { item { Banner(BannerKind.ERROR, errorText(it)) } }
            when {
                vm.loading && items.isEmpty() -> item { LoadingBlock(stringResource(R.string.loading_list)) }
                vm.error != null && items.isEmpty() -> item {
                    EmptyState(Icons.Outlined.Refresh, stringResource(R.string.notifications_load_failed), errorText(vm.error),
                        actionText = stringResource(R.string.common_retry), onAction = { vm.refresh() })
                }
                shown.isEmpty() && pendingLocal.isEmpty() -> item {
                    EmptyState(Icons.Outlined.NotificationsNone, stringResource(if (unreadOnly) R.string.notifications_empty_unread else R.string.notifications_empty), null,
                        actionText = if (unreadOnly) stringResource(R.string.notifications_view_all) else null, onAction = { unreadOnly = false })
                }
            }
            if (!active.isTeamLeader && !unreadOnly && pendingLocal.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.notifications_device_section)) }
                items(pendingLocal.size) { i ->
                    val r = pendingLocal[i]
                    SanovaCard(onClick = { nav.navigate(Routes.receipt(r.localId)) }) {
                        Text(r.localNumber, style = MaterialTheme.typography.titleMedium)
                        Text("${receiptTypeLabel(r.type)} · ${stringResource(R.string.event_saved_on_device)} · ${stringResource(R.string.status_pending)}", style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.notifications_device_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Fmt.shortDateTime(r.savedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val groups = shown.groupBy { Instant.ofEpochMilli(it.serverAt).atZone(ZoneId.systemDefault()).toLocalDate() }
            groups.forEach { (day, list) ->
                item { SectionTitle(dayLabel(day)) }
                items(list.size, key = { list[it].eventId }) { i -> NotificationRow(list[i], active.isTeamLeader) { vm.open(list[i]) { nav.navigate(it) } } }
            }
        }
    }
}

@Composable
private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.day_today, Fmt.date(day))
        today.minusDays(1) -> stringResource(R.string.day_yesterday, Fmt.date(day))
        else -> Fmt.date(day)
    }
}

@Composable
private fun NotificationRow(n: NotificationEntity, showCreator: Boolean, onClick: () -> Unit) {
    SanovaCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(n.receiptNumber, style = MaterialTheme.typography.titleMedium)
                Text(eventSummary(n), style = MaterialTheme.typography.bodyMedium)
                if (showCreator) Text(stringResource(R.string.notifications_creator, n.creatorName), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Fmt.time(n.serverAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(receiptTypeLabel(n.receiptType), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.readAt == null) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(if (n.readAt == null) R.string.notifications_unread_label else R.string.notifications_read_label), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun eventSummary(n: NotificationEntity): String = when (n.eventType) {
    "SAVED_ON_DEVICE" -> stringResource(R.string.event_saved_on_device_reported, Fmt.time(n.clientReportedAt))
    "SYNCED" -> stringResource(R.string.event_synced_summary, pcsText(n.totalPcs))
    "REJECTED" -> stringResource(R.string.event_rejected_summary) + " · " + errorText(n.summaryCode, fallback = n.summary)
    "CANCELLED" -> stringResource(R.string.event_cancelled)
    else -> n.summary
}

@HiltViewModel
class TimelineViewModel @Inject constructor(savedState: SavedStateHandle, private val online: OnlineRepository) : ViewModel() {
    val receiptId: String = savedState["serverReceiptId"] ?: ""
    var data by mutableStateOf<Cached<List<EventDto>>?>(null)
        private set

    init { viewModelScope.launch { data = online.receiptEvents(receiptId) } }
}

/** M019: thông tin phiếu hiện tại + lịch sử cập nhật; trạng thái lúc xảy ra sự kiện khác trạng thái hiện tại. */
@Composable
fun ReceiptTimelineScreen(nav: NavController, vm: TimelineViewModel = hiltViewModel()) {
    val d = vm.data
    ScreenScaffold(stringResource(R.string.timeline_title), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            when {
                d == null -> item { LoadingBlock(stringResource(R.string.loading_list)) }
                d.value == null -> item {
                    EmptyState(Icons.Outlined.Refresh, stringResource(R.string.timeline_unavailable), errorText(d.error))
                }
                else -> {
                    val events = d.value
                    val last = events.maxByOrNull { it.statusVersion }
                    if (d.fromCache) item { Banner(BannerKind.OFFLINE, stringResource(R.string.data_cached), stringResource(R.string.data_loaded_at, Fmt.dateTime(d.savedAt))) }
                    last?.let { e ->
                        item { SectionTitle(stringResource(R.string.timeline_current)) }
                        item {
                            SanovaCard {
                                Text(e.receiptNumber, style = MaterialTheme.typography.titleMedium)
                                KeyValue(stringResource(R.string.receipt_field_type), receiptTypeLabel(e.receiptType))
                                KeyValue(stringResource(R.string.receipt_field_creator), e.creatorName)
                                KeyValue(stringResource(R.string.receipt_field_total), pcsText(e.totalPcs))
                                KeyValue(stringResource(R.string.timeline_current_status), stringResource(when (e.eventType) {
                                    "SYNCED" -> R.string.status_synced
                                    "REJECTED", "CANCELLED" -> R.string.status_needs_action
                                    else -> R.string.status_pending
                                }))
                            }
                        }
                    }
                    item { SectionTitle(stringResource(R.string.timeline_history)) }
                    val sorted = events.sortedByDescending { it.statusVersion }
                    items(sorted.size) { i ->
                        val e = sorted[i]
                        SanovaCard {
                            Text(when (e.eventType) {
                                "SAVED_ON_DEVICE" -> stringResource(R.string.event_saved_on_device)
                                "SYNCED" -> stringResource(R.string.status_synced)
                                "REJECTED" -> stringResource(R.string.event_rejected_summary)
                                "CANCELLED" -> stringResource(R.string.event_cancelled)
                                else -> e.eventType
                            }, style = MaterialTheme.typography.titleSmall, color = if (e.eventType == "REJECTED") SanovaColors.Error else MaterialTheme.colorScheme.onSurface)
                            if (e.eventType == "REJECTED") Text(errorText(e.summaryCode, fallback = e.summary), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.timeline_server_at, Fmt.dateTime(parseInstant(e.serverAt))), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            e.clientReportedAt?.let { Text(stringResource(R.string.timeline_client_reported, Fmt.dateTime(parseInstant(it))), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            Text(e.creatorName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Suppress("unused")
private fun isPending(status: String) = status == BusinessStatus.PENDING_SYNC.name
