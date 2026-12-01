package com.sanova.wms.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.sanova.wms.R
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.NotificationRepository
import com.sanova.wms.core.data.repo.SyncRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.data.session.SessionState
import com.sanova.wms.feature.auth.ExpiredScreen
import com.sanova.wms.feature.auth.LoginScreen
import com.sanova.wms.feature.auth.PinSetupScreen
import com.sanova.wms.feature.auth.UnlockScreen
import com.sanova.wms.feature.auth.WarehousePickerScreen
import com.sanova.wms.feature.home.AccountScreen
import com.sanova.wms.feature.home.DeviceReceiptsScreen
import com.sanova.wms.feature.home.HomeScreen
import com.sanova.wms.feature.home.LanguageScreen
import com.sanova.wms.feature.home.LoadingDataScreen
import com.sanova.wms.feature.inbound.InboundFormScreen
import com.sanova.wms.feature.inbound.InboundLooseScreen
import com.sanova.wms.feature.inbound.InboundReviewScreen
import com.sanova.wms.feature.lookup.BoxDetailScreen
import com.sanova.wms.feature.lookup.LocationDetailScreen
import com.sanova.wms.feature.lookup.LookupScreen
import com.sanova.wms.feature.lookup.ProductDetailScreen
import com.sanova.wms.feature.move.BoxSelectScreen
import com.sanova.wms.feature.move.DestinationScreen
import com.sanova.wms.feature.move.IssueFormScreen
import com.sanova.wms.feature.move.MoveReviewScreen
import com.sanova.wms.feature.notify.NotificationsScreen
import com.sanova.wms.feature.notify.ReceiptTimelineScreen
import com.sanova.wms.feature.receipt.DraftSavedScreen
import com.sanova.wms.feature.receipt.HistoryScreen
import com.sanova.wms.feature.receipt.ReceiptDetailScreen
import com.sanova.wms.feature.receipt.SavedScreen
import com.sanova.wms.feature.returns.ReturnFormScreen
import com.sanova.wms.feature.returns.ReturnReviewScreen
import com.sanova.wms.feature.scan.ManualCodeScreen
import com.sanova.wms.feature.scan.ScanScreen
import com.sanova.wms.feature.sync.SyncProgressScreen
import com.sanova.wms.feature.sync.SyncScreen
import com.sanova.wms.feature.tl.LabelScreen
import com.sanova.wms.feature.tl.ReconItemScreen
import com.sanova.wms.feature.tl.ReconPendingScreen
import com.sanova.wms.feature.tl.ReconResultScreen
import com.sanova.wms.feature.tl.ReconScopeScreen
import com.sanova.wms.feature.tl.ReportProductScreen
import com.sanova.wms.feature.tl.ReportScreen
import com.sanova.wms.feature.tl.ShelfDetailScreen
import com.sanova.wms.feature.tl.ShelfFormScreen
import com.sanova.wms.feature.tl.ShelvesScreen
import com.sanova.wms.feature.tl.TierFormScreen
import com.sanova.wms.ui.components.AppLoadingScreen
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val SYNC = "sync"
    const val LOOKUP = "lookup"
    const val HISTORY = "history"
    const val ACCOUNT = "account"
    const val LANGUAGE = "language"
    const val PIN = "pin"
    const val DEVICE_RECEIPTS = "deviceReceipts"
    const val LOADING_DATA = "loadingData"
    const val NOTIFICATIONS = "notifications"
    const val RECEIPT = "receipt/{localId}"
    const val TIMELINE = "timeline/{serverReceiptId}"
    const val SAVED = "saved/{localId}"
    const val SYNC_PROGRESS = "syncProgress/{batchId}"
    const val INBOUND = "inbound/{localId}"
    const val INBOUND_REVIEW = "inboundReview/{localId}"
    const val INBOUND_LOOSE = "inboundLoose/{localId}"
    const val DRAFT_SAVED = "draftSaved/{localId}"
    const val BOX_SELECT = "boxSelect/{localId}"
    const val ISSUE_FORM = "issueForm/{localId}"
    const val DESTINATION = "destination/{localId}"
    const val MOVE_REVIEW = "moveReview/{localId}"
    const val RETURN_FORM = "returnForm/{localId}"
    const val RETURN_REVIEW = "returnReview/{localId}"
    const val SCAN = "scan/{target}?multi={multi}"
    const val MANUAL = "manual/{target}"
    const val LOCATION_DETAIL = "location/{locationId}"
    const val PRODUCT_DETAIL = "product/{productId}"
    const val BOX_DETAIL = "box/{boxId}"
    const val SHELVES = "shelves"
    const val SHELF_DETAIL = "shelf/{shelfId}"
    const val SHELF_FORM = "shelfForm?shelfId={shelfId}"
    const val TIER_FORM = "tierForm/{shelfId}?locationId={locationId}"
    const val LABEL = "label/{locationId}"
    const val REPORT = "report"
    const val REPORT_PRODUCT = "reportProduct/{productId}/{from}/{to}"
    const val RECON = "recon"
    const val RECON_RESULT = "reconResult/{runId}"
    const val RECON_ITEM = "reconItem/{runId}/{itemId}"
    const val RECON_PENDING = "reconPending/{from}/{to}"

    fun receipt(id: String) = "receipt/$id"
    fun timeline(id: String) = "timeline/$id"
    fun saved(id: String) = "saved/$id"
    fun syncProgress(id: String) = "syncProgress/$id"
    fun inbound(id: String) = "inbound/$id"
    fun inboundReview(id: String) = "inboundReview/$id"
    fun inboundLoose(id: String) = "inboundLoose/$id"
    fun draftSaved(id: String) = "draftSaved/$id"
    fun boxSelect(id: String) = "boxSelect/$id"
    fun issueForm(id: String) = "issueForm/$id"
    fun destination(id: String) = "destination/$id"
    fun moveReview(id: String) = "moveReview/$id"
    fun returnForm(id: String) = "returnForm/$id"
    fun returnReview(id: String) = "returnReview/$id"
    fun scan(target: String, multi: Boolean = false) = "scan/$target?multi=$multi"
    fun manual(target: String) = "manual/$target"
    fun location(id: String) = "location/$id"
    fun product(id: String) = "product/$id"
    fun box(id: String) = "box/$id"
    fun shelf(id: String) = "shelf/$id"
    fun shelfForm(id: String? = null) = if (id == null) "shelfForm" else "shelfForm?shelfId=$id"
    fun tierForm(shelfId: String, locationId: String? = null) = if (locationId == null) "tierForm/$shelfId" else "tierForm/$shelfId?locationId=$locationId"
    fun label(id: String) = "label/$id"
    fun reportProduct(productId: String, from: String, to: String) = "reportProduct/$productId/$from/$to"
    fun reconResult(id: String) = "reconResult/$id"
    fun reconItem(runId: String, itemId: String) = "reconItem/$runId/$itemId"
    fun reconPending(from: String, to: String) = "reconPending/$from/$to"
}

/** Khóa trả kết quả quét về màn trước qua SavedStateHandle. */
const val SCAN_RESULT_KEY = "scan_result"

@HiltViewModel
class AppViewModel @Inject constructor(
    val session: SessionManager,
    private val sync: SyncRepository,
    private val catalog: CatalogRepository,
    private val notifications: NotificationRepository,
    connectivity: Connectivity,
) : ViewModel() {
    val state = session.state
    val online = connectivity.online

    init {
        viewModelScope.launch {
            sync.recoverInterrupted()
            session.restore()
        }
    }

    fun onActive(wid: String) {
        viewModelScope.launch {
            if (online.value) {
                catalog.pull(wid)
                notifications.refresh(wid)
            }
        }
    }
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private fun tabsFor(teamLeader: Boolean) = if (teamLeader) listOf(
    Tab(Routes.HOME, R.string.nav_home, SanovaIcons.Home),
    Tab(Routes.LOOKUP, R.string.nav_lookup, SanovaIcons.Search),
    Tab(Routes.HISTORY, R.string.nav_history, SanovaIcons.History),
    Tab(Routes.ACCOUNT, R.string.nav_account, SanovaIcons.User),
) else listOf(
    Tab(Routes.HOME, R.string.nav_home, SanovaIcons.Home),
    Tab(Routes.SYNC, R.string.nav_sync, SanovaIcons.Sync),
    Tab(Routes.HISTORY, R.string.nav_history, SanovaIcons.History),
    Tab(Routes.ACCOUNT, R.string.nav_account, SanovaIcons.User),
)

/** Thanh điều hướng dưới (M002): nền trắng 80 dp, kẻ trên #DCE5E8; mục đang chọn có nền mint 56 × 28, icon và nhãn #005F5B. */
@Composable
private fun SanovaBottomBar(tabs: List<Tab>, current: String?, onSelect: (Tab) -> Unit) {
    Surface(color = SanovaColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(thickness = 1.dp, color = SanovaColors.OutlineVariant)
            Row(Modifier.fillMaxWidth().height(79.dp)) {
                tabs.forEach { tab ->
                    val selected = current == tab.route
                    Column(
                        Modifier.weight(1f).fillMaxHeight().selectable(selected, role = Role.Tab, onClick = { onSelect(tab) }).padding(top = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(width = 56.dp, height = 28.dp)
                                .background(if (selected) SanovaColors.PrimaryContainer else Color.Transparent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(tab.icon, contentDescription = null, modifier = Modifier.size(24.dp),
                                tint = if (selected) SanovaColors.OnPrimaryContainer else SanovaColors.OnSurfaceVariant)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(tab.label),
                            style = if (selected) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                            color = if (selected) SanovaColors.OnPrimaryContainer else SanovaColors.OnSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Chuyển tab (thanh dưới, hoặc ô "Chờ đồng bộ"/"Cần xử lý" ở Trang chủ): ngăn xếp luôn là Trang chủ → tab.
 * Không lưu/khôi phục ngăn xếp từng tab, vì Trang chủ có thể từng mở thẳng trang Đồng bộ; khôi phục ngăn xếp đó
 * khiến bấm "Trang chủ" lại hiện trang Đồng bộ. Về Trang chủ = bỏ mọi màn phía trên Trang chủ.
 */
fun NavController.navigateToTab(route: String) {
    // Bấm lại đúng tab đang đứng: giữ nguyên màn (trước đây mở lại chính tab đó nên giao diện nháy).
    if (currentDestination?.route == route) return
    if (route == Routes.HOME) {
        if (!popBackStack(Routes.HOME, inclusive = false)) navigate(Routes.HOME) { launchSingleTop = true }
        return
    }
    navigate(route) {
        popUpTo(graph.findStartDestination().id)
        launchSingleTop = true
    }
}

private const val SPLASH_MIN_MS = 800L

@Composable
fun SanovaRoot(vm: AppViewModel = hiltViewModel()) {
    val state by vm.state.collectAsState()
    // Màn tải SANOVA_Loading 1 hiện ít nhất SPLASH_MIN_MS khi mở app lạnh (phiên còn đang khôi phục) để không chớp qua;
    // xoay màn hình hay quay lại app đang chạy thì không hiện lại.
    var splashDone by rememberSaveable { mutableStateOf(state !is SessionState.Loading) }
    LaunchedEffect(Unit) {
        if (!splashDone) {
            delay(SPLASH_MIN_MS)
            splashDone = true
        }
    }
    if (!splashDone) {
        AppLoadingScreen()
        return
    }
    when (val s = state) {
        SessionState.Loading -> AppLoadingScreen()
        is SessionState.LoggedOut -> LoginScreen(s.lastUsername)
        is SessionState.NeedsUnlock -> UnlockScreen(s)
        is SessionState.Expired -> ExpiredScreen(s)
        is SessionState.ChooseWarehouse -> WarehousePickerScreen(s.warehouses) { vm.session.chooseWarehouse(it) }
        is SessionState.Active -> key(s.account.id, s.warehouse.warehouseId) {
            LaunchedEffect(Unit) { vm.onActive(s.warehouse.warehouseId) }
            MainNav(s, vm)
        }
    }
}

@Composable
private fun MainNav(active: SessionState.Active, vm: AppViewModel) {
    val nav = rememberNavController()
    val tabs = tabsFor(active.isTeamLeader)
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    androidx.compose.material3.Scaffold(
        containerColor = SanovaColors.Background,
        bottomBar = {
            if (tabs.any { it.route == current }) SanovaBottomBar(tabs, current) { tab -> nav.navigateToTab(tab.route) }
        },
    ) { padding ->
        // Tiêu thụ phần đệm của thanh điều hướng để vùng nút dưới của từng màn không cộng thêm khoảng thanh hệ thống lần nữa.
        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
        Box(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom)) {
            AppNavHost(nav, active)
        }
    }
}

@Composable
private fun AppNavHost(nav: NavHostController, active: SessionState.Active) {
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(
        nav, startDestination = Routes.HOME,
        // Chuyển màn và quay lại hiện ngay màn đích, không hiệu ứng (không có lúc hai màn đè lên nhau).
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        composable(Routes.HOME) { HomeScreen(nav, active) }
        composable(Routes.SYNC) { SyncScreen(nav) }
        composable(Routes.LOOKUP) { LookupScreen(nav, showBack = false) }
        composable("lookupPush") { LookupScreen(nav, showBack = true) }
        composable(Routes.HISTORY) { HistoryScreen(nav, active) }
        composable(Routes.ACCOUNT) { AccountScreen(nav, active) }
        composable(Routes.LANGUAGE) { LanguageScreen(back) }
        composable(Routes.PIN) { PinSetupScreen(back) }
        composable(Routes.DEVICE_RECEIPTS) { DeviceReceiptsScreen(nav) }
        composable(Routes.LOADING_DATA) { LoadingDataScreen(nav) }
        composable(Routes.NOTIFICATIONS) { NotificationsScreen(nav, active) }
        composable(Routes.RECEIPT, listOf(navArgument("localId") { type = NavType.StringType })) { ReceiptDetailScreen(nav) }
        composable(Routes.TIMELINE, listOf(navArgument("serverReceiptId") { type = NavType.StringType })) { ReceiptTimelineScreen(nav) }
        composable(Routes.SAVED, listOf(navArgument("localId") { type = NavType.StringType })) { SavedScreen(nav) }
        composable(Routes.SYNC_PROGRESS, listOf(navArgument("batchId") { type = NavType.StringType })) { SyncProgressScreen(nav) }
        composable(Routes.INBOUND, listOf(navArgument("localId") { type = NavType.StringType })) { InboundFormScreen(nav) }
        composable(Routes.INBOUND_REVIEW, listOf(navArgument("localId") { type = NavType.StringType })) { InboundReviewScreen(nav) }
        composable(Routes.INBOUND_LOOSE, listOf(navArgument("localId") { type = NavType.StringType })) { InboundLooseScreen(nav) }
        composable(Routes.DRAFT_SAVED, listOf(navArgument("localId") { type = NavType.StringType })) { DraftSavedScreen(nav) }
        composable(Routes.BOX_SELECT, listOf(navArgument("localId") { type = NavType.StringType })) { BoxSelectScreen(nav) }
        composable(Routes.ISSUE_FORM, listOf(navArgument("localId") { type = NavType.StringType })) { IssueFormScreen(nav) }
        composable(Routes.DESTINATION, listOf(navArgument("localId") { type = NavType.StringType })) { DestinationScreen(nav) }
        composable(Routes.MOVE_REVIEW, listOf(navArgument("localId") { type = NavType.StringType })) { MoveReviewScreen(nav) }
        composable(Routes.RETURN_FORM, listOf(navArgument("localId") { type = NavType.StringType })) { ReturnFormScreen(nav) }
        composable(Routes.RETURN_REVIEW, listOf(navArgument("localId") { type = NavType.StringType })) { ReturnReviewScreen(nav) }
        composable(Routes.SCAN, listOf(navArgument("target") { type = NavType.StringType },
            navArgument("multi") { type = NavType.BoolType; defaultValue = false })) { ScanScreen(nav) }
        composable(Routes.MANUAL, listOf(navArgument("target") { type = NavType.StringType })) { ManualCodeScreen(nav) }
        composable(Routes.LOCATION_DETAIL, listOf(navArgument("locationId") { type = NavType.StringType })) { LocationDetailScreen(nav) }
        composable(Routes.PRODUCT_DETAIL, listOf(navArgument("productId") { type = NavType.StringType })) { ProductDetailScreen(nav) }
        composable(Routes.BOX_DETAIL, listOf(navArgument("boxId") { type = NavType.StringType })) { BoxDetailScreen(nav) }
        composable(Routes.SHELVES) { ShelvesScreen(nav) }
        composable(Routes.SHELF_DETAIL, listOf(navArgument("shelfId") { type = NavType.StringType })) { ShelfDetailScreen(nav) }
        composable(Routes.SHELF_FORM, listOf(navArgument("shelfId") { type = NavType.StringType; nullable = true; defaultValue = null })) { ShelfFormScreen(nav) }
        composable(Routes.TIER_FORM, listOf(navArgument("shelfId") { type = NavType.StringType },
            navArgument("locationId") { type = NavType.StringType; nullable = true; defaultValue = null })) { TierFormScreen(nav) }
        composable(Routes.LABEL, listOf(navArgument("locationId") { type = NavType.StringType })) { LabelScreen(nav) }
        composable(Routes.REPORT) { ReportScreen(nav) }
        composable(Routes.REPORT_PRODUCT, listOf(navArgument("productId") { type = NavType.StringType },
            navArgument("from") { type = NavType.StringType }, navArgument("to") { type = NavType.StringType })) { ReportProductScreen(nav) }
        composable(Routes.RECON) { ReconScopeScreen(nav) }
        composable(Routes.RECON_RESULT, listOf(navArgument("runId") { type = NavType.StringType })) { ReconResultScreen(nav) }
        composable(Routes.RECON_ITEM, listOf(navArgument("runId") { type = NavType.StringType }, navArgument("itemId") { type = NavType.StringType })) { ReconItemScreen(nav) }
        composable(Routes.RECON_PENDING, listOf(navArgument("from") { type = NavType.StringType }, navArgument("to") { type = NavType.StringType })) { ReconPendingScreen(nav) }
    }
}
