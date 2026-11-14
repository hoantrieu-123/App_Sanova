package com.sanova.wms.feature.home

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Outbox
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warehouse
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.NotificationRepository
import com.sanova.wms.core.data.repo.PullResult
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.data.session.SessionState
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.feature.receipt.ReceiptCard
import com.sanova.wms.feature.receipt.openReceipt
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.TileButton
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HomeViewModel @Inject constructor(
    val session: SessionManager,
    private val receiptRepo: ReceiptRepository,
    private val catalog: CatalogRepository,
    private val notifications: NotificationRepository,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    private val aid = active?.account?.id ?: ""
    private val wid = active?.warehouse?.warehouseId ?: ""
    val online = connectivity.online
    val receipts = receiptRepo.receipts(aid, wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val unread = notifications.observe(aid, wid).map { list -> list.count { it.readAt == null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    var refreshing by mutableStateOf(false)
        private set
    var refreshError by mutableStateOf<String?>(null)
        private set

    fun refresh() {
        if (refreshing) return
        viewModelScope.launch {
            refreshing = true
            refreshError = when (val r = catalog.pull(wid)) {
                PullResult.Success -> null
                PullResult.Offline -> "OFFLINE"
                PullResult.NotSignedIn -> "SESSION_EXPIRED"
                is PullResult.Failed -> r.code
            }
            if (refreshError == null) notifications.refresh(wid)
            refreshing = false
        }
    }

    fun hasPin() = session.hasPin(aid)

    fun newReceipt(type: ReceiptType, onCreated: (String) -> Unit) {
        viewModelScope.launch { onCreated(receiptRepo.createDraft(type)) }
    }

    suspend fun unsyncedCount() = receipts.value.count {
        it.source == "LOCAL" && it.businessStatus in listOf(BusinessStatus.DRAFT.name, BusinessStatus.PENDING_SYNC.name)
    }

    fun logout() = viewModelScope.launch { session.logout() }
    fun chooseWarehouse(id: String) = session.chooseWarehouse(id)
    fun deleteDraft(localId: String) = viewModelScope.launch { receiptRepo.deleteDraft(localId) }
}

fun startReceipt(nav: NavController, type: ReceiptType, localId: String) {
    nav.navigate(
        when (type) {
            ReceiptType.INBOUND -> Routes.inbound(localId)
            ReceiptType.ISSUE, ReceiptType.TRANSFER -> Routes.boxSelect(localId)
            ReceiptType.RETURN -> Routes.returnForm(localId)
        },
    )
}

@Composable
fun HomeScreen(nav: NavController, active: SessionState.Active, vm: HomeViewModel = hiltViewModel()) {
    val online by vm.online.collectAsState()
    val receipts by vm.receipts.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val unread by vm.unread.collectAsState()
    val local = receipts.filter { it.source == "LOCAL" }
    ScreenScaffold(
        title = stringResource(R.string.home_title, active.warehouse.code),
        onBack = null,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.NOTIFICATIONS) }) {
                BadgedBox(badge = { if (unread > 0) Badge { Text("$unread") } }) {
                    Icon(Icons.Filled.Notifications, contentDescription = stringResource(R.string.cd_open_notifications))
                }
            }
            IconButton(onClick = { vm.refresh() }, enabled = !vm.refreshing) {
                Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.cd_download_data))
            }
        },
    ) { padding ->
        PageColumn(padding) {
            item {
                Text("${active.account.displayName} · ${stringResource(if (active.isTeamLeader) R.string.role_team_leader else R.string.role_employee)}",
                    style = MaterialTheme.typography.titleMedium)
                DataStamp(cursor?.lastSuccessAt)
            }
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            vm.refreshError?.let { code -> item { Banner(BannerKind.WARNING, stringResource(R.string.refresh_failed), errorText(code)) } }
            if (!vm.hasPin()) item {
                Banner(BannerKind.INFO, stringResource(R.string.home_pin_hint_title), stringResource(R.string.home_pin_hint),
                    actionText = stringResource(R.string.home_pin_hint_action), onAction = { nav.navigate(Routes.PIN) })
            }
            if (active.isTeamLeader) {
                item { SectionTitle(stringResource(R.string.home_manage)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        TileButton(stringResource(R.string.uc_reconcile), Icons.Filled.FactCheck, { nav.navigate(Routes.RECON) }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_shelves), Icons.Filled.ViewModule, { nav.navigate(Routes.SHELVES) }, Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        TileButton(stringResource(R.string.uc_report), Icons.Filled.Assessment, { nav.navigate(Routes.REPORT) }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_lookup), Icons.AutoMirrored.Filled.ManageSearch, { nav.navigate(Routes.LOOKUP) }, Modifier.weight(1f))
                    }
                }
                item {
                    SanovaCard {
                        Text(stringResource(R.string.home_scope), style = MaterialTheme.typography.titleMedium)
                        KeyValue(stringResource(R.string.home_scope_warehouse), active.warehouse.name)
                        KeyValue(stringResource(R.string.home_scope_figures), stringResource(R.string.scope_on_shelf))
                    }
                }
            } else {
                item { SectionTitle(stringResource(R.string.home_operations)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        TileButton(stringResource(R.string.uc_inbound), Icons.Filled.MoveToInbox,
                            { vm.newReceipt(ReceiptType.INBOUND) { startReceipt(nav, ReceiptType.INBOUND, it) } }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_issue), Icons.Filled.Outbox,
                            { vm.newReceipt(ReceiptType.ISSUE) { startReceipt(nav, ReceiptType.ISSUE, it) } }, Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        TileButton(stringResource(R.string.uc_transfer), Icons.Filled.SwapHoriz,
                            { vm.newReceipt(ReceiptType.TRANSFER) { startReceipt(nav, ReceiptType.TRANSFER, it) } }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_return), Icons.AutoMirrored.Filled.Undo,
                            { vm.newReceipt(ReceiptType.RETURN) { startReceipt(nav, ReceiptType.RETURN, it) } }, Modifier.weight(1f))
                    }
                }
                item {
                    NavRow(stringResource(R.string.uc_lookup), stringResource(R.string.home_lookup_hint), Icons.AutoMirrored.Filled.ManageSearch,
                        onClick = { nav.navigate("lookupPush") })
                }
                item { SectionTitle(stringResource(R.string.home_device_receipts)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        val pending = local.count { it.businessStatus == BusinessStatus.PENDING_SYNC.name }
                        val needs = local.count { it.businessStatus == BusinessStatus.NEEDS_ACTION.name }
                        val drafts = local.count { it.businessStatus == BusinessStatus.DRAFT.name }
                        StatTile(pending, stringResource(R.string.status_pending), Modifier.weight(1f)) { nav.navigate(Routes.SYNC) }
                        StatTile(needs, stringResource(R.string.status_needs_action), Modifier.weight(1f)) { nav.navigate(Routes.SYNC) }
                        StatTile(drafts, stringResource(R.string.status_draft_plural), Modifier.weight(1f)) { nav.navigate(Routes.DEVICE_RECEIPTS) }
                    }
                }
                item {
                    OutlinedButton(onClick = { nav.navigate(Routes.DEVICE_RECEIPTS) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.home_view_device_receipts))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(count: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    SanovaCard(modifier, onClick = onClick) {
        Text("$count", style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AccountScreen(nav: NavController, active: SessionState.Active, vm: HomeViewModel = hiltViewModel()) {
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var unsynced by rememberSaveable { mutableIntStateOf(0) }
    var pickWarehouse by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ScreenScaffold(stringResource(R.string.nav_account), onBack = null) { padding ->
        PageColumn(padding) {
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.account_name), active.account.displayName)
                    KeyValue(stringResource(R.string.account_code), active.account.employeeCode)
                    KeyValue(stringResource(R.string.account_role), stringResource(if (active.isTeamLeader) R.string.role_team_leader else R.string.role_employee))
                    KeyValue(stringResource(R.string.account_warehouse), active.warehouse.name)
                }
            }
            item {
                NavRow(stringResource(R.string.account_offline_unlock), stringResource(if (vm.hasPin()) R.string.account_pin_set else R.string.account_pin_not_set),
                    Icons.Filled.Lock, onClick = { nav.navigate(Routes.PIN) })
            }
            if (!active.isTeamLeader) item {
                NavRow(stringResource(R.string.home_device_receipts), stringResource(R.string.account_device_receipts_hint), Icons.Filled.ReceiptLong,
                    onClick = { nav.navigate(Routes.DEVICE_RECEIPTS) })
            }
            if (active.warehouses.size > 1) item {
                NavRow(stringResource(R.string.account_switch_warehouse), active.warehouse.code, Icons.Filled.Warehouse, onClick = { pickWarehouse = true })
            }
            item { NavRow(stringResource(R.string.account_language), stringResource(R.string.account_language_hint), Icons.Filled.Language, onClick = { nav.navigate(Routes.LANGUAGE) }) }
            item {
                OutlinedButton(onClick = {
                    scope.launch { unsynced = vm.unsyncedCount(); confirmLogout = true }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.account_logout)) }
            }
        }
    }
    if (confirmLogout) {
        ConfirmDialog(
            title = stringResource(R.string.logout_title),
            message = if (unsynced > 0) stringResource(R.string.logout_message_unsynced, unsynced) else stringResource(R.string.logout_message),
            confirmText = stringResource(R.string.account_logout),
            onConfirm = { confirmLogout = false; vm.logout() },
            onDismiss = { confirmLogout = false },
        )
    }
    if (pickWarehouse) {
        com.sanova.wms.ui.components.SelectorSheet(
            title = stringResource(R.string.account_switch_warehouse),
            options = active.warehouses.map { com.sanova.wms.ui.components.SelectorOption(it.warehouseId, it.name, it.code) },
            selectedId = active.warehouse.warehouseId,
            onSelect = { pickWarehouse = false; vm.chooseWarehouse(it.id) },
            onDismiss = { pickWarehouse = false },
        )
    }
}

@Composable
fun LanguageScreen(onBack: () -> Unit) {
    val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val options = listOf("" to R.string.language_system, "vi" to R.string.language_vi, "en" to R.string.language_en)
    ScreenScaffold(stringResource(R.string.account_language), onBack = onBack) { padding ->
        PageColumn(padding) {
            options.forEach { (tag, label) ->
                item {
                    val selected = if (tag.isEmpty()) current.isEmpty() else current.startsWith(tag)
                    SanovaCard(Modifier.selectable(selected, role = Role.RadioButton) {
                        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                            RadioButton(selected = selected, onClick = null)
                            Spacer(Modifier.size(Spacing.sm))
                            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            item { Text(stringResource(R.string.language_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun DeviceReceiptsScreen(nav: NavController, vm: HomeViewModel = hiltViewModel()) {
    val receipts by vm.receipts.collectAsState()
    val online by vm.online.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val local = receipts.filter { it.source == "LOCAL" }
    val drafts = local.filter { it.businessStatus == BusinessStatus.DRAFT.name }
    val pending = local.filter { it.businessStatus == BusinessStatus.PENDING_SYNC.name }
    ScreenScaffold(stringResource(R.string.home_device_receipts), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding) {
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            item {
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.device_tab_drafts, drafts.size)) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.device_tab_pending, pending.size)) })
                }
            }
            val list: List<ReceiptEntity> = if (tab == 0) drafts else pending
            if (list.isEmpty()) item { EmptyState(Icons.Outlined.Description, stringResource(R.string.device_empty), null) }
            items(list.size) { i ->
                val r = list[i]
                ReceiptCard(r, showCreator = false, onClick = { openReceipt(nav, r) }, onDelete = if (r.businessStatus == BusinessStatus.DRAFT.name) ({ deleteId = r.localId }) else null)
            }
        }
    }
    deleteId?.let { id ->
        ConfirmDialog(stringResource(R.string.draft_delete_title), stringResource(R.string.draft_delete_message), stringResource(R.string.draft_delete),
            onConfirm = { vm.deleteDraft(id); deleteId = null }, onDismiss = { deleteId = null }, destructive = true)
    }
}

@Composable
fun ArrowCompareIcon() = Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null)
