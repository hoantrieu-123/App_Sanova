package com.sanova.wms.feature.home

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.repo.CatalogRefresher
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.NotificationRepository
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.data.session.SessionState
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.core.update.AppUpdater
import com.sanova.wms.core.update.UpdateCheck
import com.sanova.wms.core.update.UpdateState
import com.sanova.wms.feature.receipt.ReceiptCard
import com.sanova.wms.feature.receipt.openReceipt
import com.sanova.wms.feature.update.UpdateBanner
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomBarSurface
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.CountBadge
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LinkButton
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.SanovaChip
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SecondaryButton
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TileButton
import com.sanova.wms.ui.components.TopBarIcon
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.nav.navigateToTab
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
class HomeViewModel @Inject constructor(
    val session: SessionManager,
    private val receiptRepo: ReceiptRepository,
    catalog: CatalogRepository,
    private val notifications: NotificationRepository,
    db: SanovaDatabase,
    connectivity: Connectivity,
    private val updater: AppUpdater,
) : ViewModel() {
    private val active = session.active
    private val aid = active?.account?.id ?: ""
    private val wid = active?.warehouse?.warehouseId ?: ""
    private val teamLeader = active?.isTeamLeader == true
    val online = connectivity.online
    val receipts = receiptRepo.receipts(aid, wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Số trên chuông = số "Chưa đọc (n)" ở màn Thông báo. Mở màn Thông báo không làm giảm; chỉ giảm khi người dùng mở
     * từng thông báo (hoặc chọn "Đọc tất cả"). Nhân viên: phiếu chờ đồng bộ trên máy cũng tính là chưa đọc, như màn Thông báo.
     */
    val unread = combine(notifications.observe(aid, wid), db.receipts().pending(aid, wid)) { items, pending ->
        items.count { it.readAt == null } + if (teamLeader) 0 else pending.size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    private var lastNotificationPull = 0L

    /** Tải thông báo mới khi về Trang chủ (tối đa một lần mỗi 30 giây) để số trên chuông theo kịp máy chủ. */
    fun refreshNotifications() {
        val now = System.currentTimeMillis()
        if (!online.value || now - lastNotificationPull < 30_000) return
        lastNotificationPull = now
        viewModelScope.launch { notifications.refresh(wid) }
    }

    /** Cập nhật app từ GitHub Releases (AppUpdater dùng chung toàn app: tải tiếp khi rời màn hình). */
    val update = updater.state
    val updateCheck = updater.checkStatus
    val appVersion = updater.versionName
    fun checkUpdate(force: Boolean = false) = updater.checkForUpdate(force)
    fun startUpdate() = updater.downloadAndInstall()
    fun installUpdate() = updater.install()

    fun newReceipt(type: ReceiptType, onCreated: (String) -> Unit) {
        viewModelScope.launch { onCreated(receiptRepo.createDraft(type)) }
    }

    suspend fun unsyncedCount() = receipts.value.count {
        it.source == "LOCAL" && it.businessStatus in listOf(BusinessStatus.DRAFT.name, BusinessStatus.PENDING_SYNC.name)
    }

    fun logout() = viewModelScope.launch { session.logout() }
    fun chooseWarehouse(id: String) = session.chooseWarehouse(id)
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

/** Thanh tiêu đề trang chủ: chuông thông báo (badge số chưa đọc) + tải dữ liệu (M002/M010). */
@Composable
private fun HomeActions(nav: NavController, unread: Int) {
    TopBarIcon(SanovaIcons.Bell,
        if (unread > 0) stringResource(R.string.cd_open_notifications_unread, unread.toString()) else stringResource(R.string.cd_open_notifications),
        onClick = { nav.navigate(Routes.NOTIFICATIONS) },
        badge = if (unread > 0) ({ CountBadge(unread, Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp)) }) else null)
    TopBarIcon(SanovaIcons.DownloadData, stringResource(R.string.cd_download_data), onClick = { nav.navigate(Routes.LOADING_DATA) }, iconSize = 28.dp)
}

@Composable
fun HomeScreen(nav: NavController, active: SessionState.Active, vm: HomeViewModel = hiltViewModel()) {
    val online by vm.online.collectAsState()
    val receipts by vm.receipts.collectAsState()
    val cursor by vm.cursor.collectAsState()
    val unread by vm.unread.collectAsState()
    val update by vm.update.collectAsState()
    LaunchedEffect(online) {
        if (online) {
            vm.refreshNotifications()
            vm.checkUpdate()
        }
    }
    val local = receipts.filter { it.source == "LOCAL" }
    ScreenScaffold(
        title = stringResource(R.string.home_title, active.warehouse.code),
        onBack = null,
        actions = { HomeActions(nav, unread) },
    ) { padding ->
        PageColumn(padding) {
            item {
                Text("${active.account.displayName} · ${stringResource(if (active.isTeamLeader) R.string.role_team_leader else R.string.role_employee)}",
                    style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Spacer(Modifier.height(Spacing.lg))
                DataStamp(cursor?.lastSuccessAt)
            }
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            if (update != UpdateState.None) item { UpdateBanner(update, vm::startUpdate, vm::installUpdate) }
            if (active.isTeamLeader) {
                // M010
                item { SectionTitle(stringResource(R.string.home_manage)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        TileButton(stringResource(R.string.uc_reconcile), SanovaIcons.Reconcile, { nav.navigate(Routes.RECON) }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_shelves), SanovaIcons.Shelf, { nav.navigate(Routes.SHELVES) }, Modifier.weight(1f), image = R.drawable.ic_shelf)
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        TileButton(stringResource(R.string.uc_report), SanovaIcons.Report, { nav.navigate(Routes.REPORT) }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.home_lookup_title), SanovaIcons.Search, { nav.navigateToTab(Routes.LOOKUP) }, Modifier.weight(1f))
                    }
                }
                item {
                    SanovaCard {
                        Text(stringResource(R.string.home_scope), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                        Spacer(Modifier.height(Spacing.xs))
                        KeyValue(stringResource(R.string.home_scope_warehouse), active.warehouse.code)
                        KeyValue(stringResource(R.string.home_scope_figures), stringResource(R.string.scope_on_shelf))
                    }
                }
            } else {
                // M002
                item { SectionTitle(stringResource(R.string.home_operations)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        TileButton(stringResource(R.string.uc_inbound), SanovaIcons.Inbound,
                            { vm.newReceipt(ReceiptType.INBOUND) { startReceipt(nav, ReceiptType.INBOUND, it) } }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_issue), SanovaIcons.Outbound,
                            { vm.newReceipt(ReceiptType.ISSUE) { startReceipt(nav, ReceiptType.ISSUE, it) } }, Modifier.weight(1f))
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        TileButton(stringResource(R.string.uc_transfer), SanovaIcons.Transfer,
                            { vm.newReceipt(ReceiptType.TRANSFER) { startReceipt(nav, ReceiptType.TRANSFER, it) } }, Modifier.weight(1f))
                        TileButton(stringResource(R.string.uc_return), SanovaIcons.Return,
                            { vm.newReceipt(ReceiptType.RETURN) { startReceipt(nav, ReceiptType.RETURN, it) } }, Modifier.weight(1f))
                    }
                }
                item {
                    // M002: thẻ cách ô chức năng 16 dp (khoảng cách danh sách 12 + 4)
                    NavRow(stringResource(R.string.home_lookup_title), stringResource(R.string.home_lookup_hint), SanovaIcons.Search,
                        onClick = { nav.navigate("lookupPush") }, modifier = Modifier.padding(vertical = Spacing.xs))
                }
                item { SectionTitle(stringResource(R.string.home_device_receipts)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        val pending = local.count { it.businessStatus == BusinessStatus.PENDING_SYNC.name }
                        val needs = local.count { it.businessStatus == BusinessStatus.NEEDS_ACTION.name }
                        val drafts = local.count { it.businessStatus == BusinessStatus.DRAFT.name }
                        StatTile(pending, stringResource(R.string.status_pending), Modifier.weight(1f)) { nav.navigateToTab(Routes.SYNC) }
                        StatTile(needs, stringResource(R.string.status_needs_action), Modifier.weight(1f), highlight = needs > 0) { nav.navigateToTab(Routes.SYNC) }
                        StatTile(drafts, stringResource(R.string.status_draft_plural), Modifier.weight(1f)) { nav.navigate(Routes.DEVICE_RECEIPTS) }
                    }
                }
                item { LinkButton(stringResource(R.string.home_view_device_receipts), { nav.navigate(Routes.DEVICE_RECEIPTS) }, Modifier.fillMaxWidth()) }
            }
        }
    }
}

/** Ô thống kê M002: 96 dp, bo 12, không viền; "Cần xử lý" nền #EEF2F4 khi có phiếu cần xử lý. Số Bold 24, nhãn R12. */
@Composable
private fun StatTile(count: Int, label: String, modifier: Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    SanovaCard(
        modifier.heightIn(min = 96.dp),
        onClick = onClick,
        border = false,
        containerColor = if (highlight) SanovaColors.NeutralContainer else SanovaColors.Surface,
        contentPadding = PaddingValues(Spacing.md),
    ) {
        Text("$count", style = MaterialTheme.typography.headlineSmall, color = SanovaColors.OnSurface)
        Text(label, style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
    }
}

/** M007/M013: đang tải dữ liệu mới; có thể quay lại trong khi tải. Tải xong tự quay về màn trước. */
@HiltViewModel
class LoadingDataViewModel @Inject constructor(session: SessionManager, private val refresher: CatalogRefresher) : ViewModel() {
    val state = refresher.state

    init {
        refresher.start(session.active?.warehouse?.warehouseId ?: "")
    }
}

@Composable
fun LoadingDataScreen(nav: NavController, vm: LoadingDataViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    LaunchedEffect(state) { if (state == CatalogRefresher.State.Done) nav.popBackStack() }
    ScreenScaffold(stringResource(R.string.loading_data_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomBarSurface { SecondaryButton(stringResource(R.string.common_back), { nav.popBackStack() }, Modifier.fillMaxWidth()) }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                SanovaCard {
                    Text(stringResource(R.string.loading_list), style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                    Spacer(Modifier.height(Spacing.sm))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.loading_received), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            color = SanovaColors.OnSurfaceVariant)
                        Text(stringResource(if (state == CatalogRefresher.State.Done) R.string.loading_done else R.string.loading_wait), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface)
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    if (state == CatalogRefresher.State.Running) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), color = SanovaColors.Primary, trackColor = SanovaColors.NeutralContainer)
                    } else {
                        LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth().height(4.dp), color = SanovaColors.Primary,
                            trackColor = SanovaColors.NeutralContainer, drawStopIndicator = {})
                    }
                }
            }
            item {
                when (val s = state) {
                    is CatalogRefresher.State.Failed -> Banner(BannerKind.WARNING, stringResource(R.string.refresh_failed), errorText(s.code))
                    else -> Banner(BannerKind.INFO, stringResource(R.string.loading_no_result_title), stringResource(R.string.loading_no_result_message))
                }
            }
        }
    }
}

/** M005/M011: thông tin tài khoản, các dòng điều hướng và nút "Đăng xuất" viền. */
@Composable
fun AccountScreen(nav: NavController, active: SessionState.Active, vm: HomeViewModel = hiltViewModel()) {
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var unsynced by rememberSaveable { mutableIntStateOf(0) }
    var pickWarehouse by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val update by vm.update.collectAsState()
    val updateCheck by vm.updateCheck.collectAsState()
    ScreenScaffold(stringResource(R.string.nav_account), onBack = null) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.account_name), active.account.displayName)
                    KeyValue(stringResource(R.string.account_code), active.account.employeeCode)
                    KeyValue(stringResource(R.string.account_role), stringResource(if (active.isTeamLeader) R.string.role_team_leader else R.string.role_employee))
                    KeyValue(stringResource(R.string.account_warehouse), active.warehouse.code)
                    KeyValue(stringResource(R.string.account_version), vm.appVersion)
                }
            }
            if (update != UpdateState.None) item { UpdateBanner(update, vm::startUpdate, vm::installUpdate) }
            item {
                val checkText = when (updateCheck) {
                    UpdateCheck.CHECKING -> stringResource(R.string.update_checking)
                    UpdateCheck.UP_TO_DATE -> stringResource(R.string.update_up_to_date)
                    UpdateCheck.ERROR -> stringResource(R.string.update_check_failed)
                    UpdateCheck.AVAILABLE, UpdateCheck.IDLE -> null
                }
                NavRow(stringResource(R.string.update_check), checkText, SanovaIcons.Refresh, onClick = { vm.checkUpdate(force = true) })
            }
            item {
                NavRow(stringResource(R.string.account_offline_unlock), stringResource(R.string.account_offline_unlock_hint), SanovaIcons.User,
                    onClick = { nav.navigate(Routes.PIN) })
            }
            item {
                NavRow(stringResource(R.string.home_device_receipts), stringResource(R.string.account_device_receipts_hint), SanovaIcons.Save,
                    onClick = { nav.navigate(Routes.DEVICE_RECEIPTS) })
            }
            if (active.warehouses.size > 1) item {
                NavRow(stringResource(R.string.account_switch_warehouse), active.warehouse.code, SanovaIcons.Home, onClick = { pickWarehouse = true })
            }
            item {
                NavRow(stringResource(R.string.account_language), currentLanguageLabel(), SanovaIcons.User, onClick = { nav.navigate(Routes.LANGUAGE) })
            }
            item {
                SecondaryButton(stringResource(R.string.account_logout), onClick = {
                    scope.launch { unsynced = vm.unsyncedCount(); confirmLogout = true }
                }, modifier = Modifier.fillMaxWidth())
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
        SelectorSheet(
            title = stringResource(R.string.account_switch_warehouse),
            options = active.warehouses.map { SelectorOption(it.warehouseId, it.name, it.code) },
            selectedId = active.warehouse.warehouseId,
            onSelect = { pickWarehouse = false; vm.chooseWarehouse(it.id) },
            onDismiss = { pickWarehouse = false },
        )
    }
}

/** Tên ngôn ngữ đang dùng (M005: "Tiếng Việt"). */
@Composable
private fun currentLanguageLabel(): String {
    val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    return stringResource(
        when {
            tags.isEmpty() -> R.string.language_system
            tags.startsWith("vi") -> R.string.language_vi
            else -> R.string.language_en
        },
    )
}

@Composable
fun LanguageScreen(onBack: () -> Unit) {
    val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val options = listOf("" to R.string.language_system, "vi" to R.string.language_vi, "en" to R.string.language_en)
    ScreenScaffold(stringResource(R.string.account_language), onBack = onBack) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            options.forEach { (tag, label) ->
                item {
                    val selected = if (tag.isEmpty()) current.isEmpty() else current.startsWith(tag)
                    SanovaCard(Modifier.selectable(selected, role = Role.RadioButton) {
                        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                    }, selected = selected) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                            RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = SanovaColors.Primary))
                            Spacer(Modifier.size(Spacing.sm))
                            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, color = SanovaColors.OnSurface)
                        }
                    }
                }
            }
        }
    }
}

/** M006/M012: banner ngoại tuyến, chip "Bản nháp" / "Chờ đồng bộ", danh sách thẻ phiếu. */
@Composable
fun DeviceReceiptsScreen(nav: NavController, vm: HomeViewModel = hiltViewModel()) {
    val receipts by vm.receipts.collectAsState()
    val online by vm.online.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val local = receipts.filter { it.source == "LOCAL" }
    val drafts = local.filter { it.businessStatus == BusinessStatus.DRAFT.name }
    val pending = local.filter { it.businessStatus == BusinessStatus.PENDING_SYNC.name }
    ScreenScaffold(stringResource(R.string.home_device_receipts), onBack = { nav.popBackStack() }) { padding ->
        PageColumn(padding, spacing = Spacing.sm) {
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    SanovaChip(stringResource(R.string.device_tab_drafts), tab == 0, { tab = 0 })
                    SanovaChip(stringResource(R.string.device_tab_pending), tab == 1, { tab = 1 })
                }
            }
            val list: List<ReceiptEntity> = if (tab == 0) drafts else pending
            if (list.isEmpty()) item { EmptyState(SanovaIcons.Save, stringResource(R.string.device_empty), null) }
            items(list.size, key = { list[it].localId }) { i ->
                val r = list[i]
                ReceiptCard(r, showCreator = true, onClick = { openReceipt(nav, r) })
            }
        }
    }
}
