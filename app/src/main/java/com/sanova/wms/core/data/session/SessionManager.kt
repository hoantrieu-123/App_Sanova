package com.sanova.wms.core.data.session

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.work.WorkManager
import com.sanova.wms.core.data.db.AccountEntity
import com.sanova.wms.core.data.db.AccountWarehouseEntity
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.LoginRequest
import com.sanova.wms.core.data.net.RefreshRequest
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.net.SessionResponse
import com.sanova.wms.core.data.net.apiCall
import com.sanova.wms.core.domain.ErrorCodes
import com.sanova.wms.core.domain.Role
import dagger.hilt.android.qualifiers.ApplicationContext
import com.sanova.wms.core.domain.ServerTime
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SessionState {
    data object Loading : SessionState
    data class LoggedOut(val lastUsername: String?) : SessionState
    data class NeedsUnlock(val account: AccountEntity, val grantExpiresAt: Long) : SessionState
    /** Phiên hết hạn/thu hồi: phải đăng nhập lại khi có mạng; phiếu trên máy được giữ. */
    data class Expired(val account: AccountEntity?, val reason: String) : SessionState
    data class ChooseWarehouse(val account: AccountEntity, val warehouses: List<AccountWarehouseEntity>, val online: Boolean) : SessionState
    data class Active(
        val account: AccountEntity,
        val warehouse: AccountWarehouseEntity,
        val warehouses: List<AccountWarehouseEntity>,
        /** Phiên mở bằng máy chủ (có token) hay mở khóa ngoại tuyến. */
        val online: Boolean,
    ) : SessionState {
        val role: Role get() = Role.fromWire(warehouse.role)
        val isTeamLeader: Boolean get() = role == Role.TEAM_LEADER
    }
}

sealed interface LoginOutcome {
    data object Success : LoginOutcome
    data class Failed(val code: String, val message: String?) : LoginOutcome
    /** Máy không có mạng. */
    data object Offline : LoginOutcome
    /** Có mạng nhưng không tới được máy chủ (sai địa chỉ, máy chủ tắt, tường lửa) hoặc máy chủ không phản hồi. */
    data object ServerUnreachable : LoginOutcome
}

sealed interface UnlockOutcome {
    data object Success : UnlockOutcome
    data class Wrong(val remaining: Int) : UnlockOutcome
    data class LockedUntil(val until: Long) : UnlockOutcome
    data object Expired : UnlockOutcome
}

@Singleton
class Connectivity @Inject constructor(@ApplicationContext context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(current())
    val online: StateFlow<Boolean> = _online.asStateFlow()

    init {
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { _online.value = true }
            override fun onLost(network: Network) { _online.value = current() }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { _online.value = current() }
        })
    }

    fun current(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

@Singleton
class SessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: SecureStore,
    private val db: SanovaDatabase,
    private val api: Provider<SanovaApi>,
    private val connectivity: Connectivity,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()
    private val refreshMutex = Mutex()

    val active: SessionState.Active? get() = _state.value as? SessionState.Active

    fun accessToken(): String? = effectiveAccountId()?.let { store.get("access:$it") }

    /**
     * Tài khoản dùng cho công việc nền (WorkManager sau khi tiến trình bị kill): phiên đang mở, hoặc tài khoản cuối cùng
     * chưa đăng xuất. Không bao giờ dùng danh tính khác với tài khoản đã ủy quyền gửi.
     */
    fun effectiveAccountId(): String? = currentAccountId()
        ?: store.getPlain(LAST_ACCOUNT)?.takeIf { store.getPlain("logged_out:$it") != "1" && _state.value !is SessionState.LoggedOut }

    fun canSendFor(accountId: String): Boolean =
        effectiveAccountId() == accountId && store.get("refresh:$accountId") != null && _state.value !is SessionState.Expired

    fun currentAccountId(): String? = when (val s = _state.value) {
        is SessionState.Active -> s.account.id
        is SessionState.ChooseWarehouse -> s.account.id
        else -> null
    }

    suspend fun restore() {
        val aid = store.getPlain(LAST_ACCOUNT)
        val lastUsername = store.getPlain(LAST_USERNAME)
        val account = aid?.let { db.accounts().account(it) }
        if (account == null || store.getPlain("logged_out:${account.id}") == "1") {
            _state.value = SessionState.LoggedOut(lastUsername)
            return
        }
        val refresh = store.get("refresh:${account.id}")
        if (refresh != null && connectivity.current()) {
            when (val r = apiCall { api.get().refresh(RefreshRequest(refresh, store.deviceId)) }) {
                is ApiResult.Ok -> { applySession(r.value); return }
                is ApiResult.Http -> if (r.status == 401 || r.status == 403) {
                    _state.value = SessionState.Expired(account, r.problem?.code ?: ErrorCodes.SESSION_EXPIRED)
                    return
                }
                else -> Unit // mạng chập chờn: thử mở ngoại tuyến
            }
        }
        offlinePath(account)
    }

    /** Mã kho dùng gần nhất của tài khoản — chỉ đọc, để hiển thị "Kho làm việc" ở màn mở khóa ngoại tuyến. */
    suspend fun lastWarehouseCode(accountId: String): String? {
        val list = db.accounts().warehouses(accountId)
        val preferred = store.getPlain("last_wh:$accountId")
        return (list.firstOrNull { it.warehouseId == preferred } ?: list.singleOrNull())?.code
    }

    private fun offlinePath(account: AccountEntity) {
        val grant = store.get("grant:${account.id}")?.toLongOrNull()
        val now = System.currentTimeMillis()
        _state.value = when {
            grant == null || grant <= now -> SessionState.Expired(account, "GRANT_EXPIRED")
            !hasPin(account.id) -> SessionState.Expired(account, "NO_PIN")
            else -> SessionState.NeedsUnlock(account, grant)
        }
    }

    suspend fun login(username: String, password: String): LoginOutcome {
        if (!connectivity.current()) return LoginOutcome.Offline
        val req = LoginRequest(username.trim(), password, store.deviceId, Build.MODEL)
        return when (val r = apiCall { api.get().login(req) }) {
            is ApiResult.Ok -> { applySession(r.value); LoginOutcome.Success }
            is ApiResult.Http -> LoginOutcome.Failed(r.problem?.code ?: "HTTP_${r.status}", r.problem?.message)
            is ApiResult.NotSent -> when {
                r.reason == "TLS_FAILED" -> LoginOutcome.Failed("TLS_FAILED", null)
                !connectivity.current() -> LoginOutcome.Offline
                else -> LoginOutcome.ServerUnreachable
            }
            // Đăng nhập lặp lại không gây hại (chỉ tạo thêm phiên), nên timeout cũng báo là không tới được máy chủ.
            is ApiResult.MaybeSent -> if (connectivity.current()) LoginOutcome.ServerUnreachable else LoginOutcome.Offline
        }
    }

    private suspend fun applySession(s: SessionResponse) {
        val aid = s.user.id
        store.put("access:$aid", s.accessToken)
        store.put("refresh:$aid", s.refreshToken)
        store.put("grant:$aid", ServerTime.parse(s.offlineGrantExpiresAt).toEpochMilli().toString())
        store.putPlain(LAST_ACCOUNT, aid)
        store.putPlain(LAST_USERNAME, s.user.username)
        store.putPlain("logged_out:$aid", null)
        val account = AccountEntity(aid, s.user.username, s.user.displayName, s.user.employeeCode, System.currentTimeMillis())
        db.accounts().upsertAccount(account)
        db.accounts().clearWarehouses(aid)
        val whs = s.warehouses.map { AccountWarehouseEntity(aid, it.id, it.code, it.name, it.role, it.businessTimeZone, it.ledgerStartDate) }
        db.accounts().upsertWarehouses(whs)
        selectWarehouse(account, whs, online = true)
    }

    private fun selectWarehouse(account: AccountEntity, whs: List<AccountWarehouseEntity>, online: Boolean) {
        val preferred = store.getPlain("last_wh:${account.id}")
        val chosen = whs.firstOrNull { it.warehouseId == preferred } ?: whs.singleOrNull()
        _state.value = if (chosen != null) SessionState.Active(account, chosen, whs, online)
        else SessionState.ChooseWarehouse(account, whs, online)
    }

    /** Đổi kho: cache/hàng đợi phân vùng theo warehouseId nên không lẫn dữ liệu. */
    fun chooseWarehouse(warehouseId: String) {
        val s = _state.value
        val (account, whs, online) = when (s) {
            is SessionState.Active -> Triple(s.account, s.warehouses, s.online)
            is SessionState.ChooseWarehouse -> Triple(s.account, s.warehouses, s.online)
            else -> return
        }
        val chosen = whs.firstOrNull { it.warehouseId == warehouseId } ?: return
        store.putPlain("last_wh:${account.id}", warehouseId)
        _state.value = SessionState.Active(account, chosen, whs, online)
    }

    fun hasPin(accountId: String) = store.get("pin:$accountId") != null

    fun setPin(pin: String): Boolean {
        val aid = currentAccountId() ?: return false
        if (!PinHasher.isValidFormat(pin)) return false
        store.put("pin:$aid", PinHasher.hash(pin))
        store.putPlain("pin_fails:$aid", null)
        return true
    }

    suspend fun unlock(pin: String): UnlockOutcome {
        val s = _state.value as? SessionState.NeedsUnlock ?: return UnlockOutcome.Expired
        val aid = s.account.id
        val now = System.currentTimeMillis()
        if (s.grantExpiresAt <= now) {
            _state.value = SessionState.Expired(s.account, "GRANT_EXPIRED")
            return UnlockOutcome.Expired
        }
        store.getPlain("pin_lock:$aid")?.toLongOrNull()?.let { if (it > now) return UnlockOutcome.LockedUntil(it) }
        val stored = store.get("pin:$aid") ?: return UnlockOutcome.Expired
        if (PinHasher.verify(pin, stored)) {
            store.putPlain("pin_fails:$aid", null)
            store.putPlain("pin_lock:$aid", null)
            selectWarehouse(s.account, db.accounts().warehouses(aid), online = false)
            return UnlockOutcome.Success
        }
        // Sai mã chỉ khóa tạm; không xóa nháp/phiếu.
        val fails = (store.getPlain("pin_fails:$aid")?.toIntOrNull() ?: 0) + 1
        return if (fails >= MAX_PIN_FAILS) {
            val until = now + PIN_LOCK_MS
            store.putPlain("pin_lock:$aid", until.toString())
            store.putPlain("pin_fails:$aid", null)
            UnlockOutcome.LockedUntil(until)
        } else {
            store.putPlain("pin_fails:$aid", fails.toString())
            UnlockOutcome.Wrong(MAX_PIN_FAILS - fails)
        }
    }

    /** Gọi từ Authenticator khi nhận 401. Trả token mới hoặc null (phiên hết hạn → giữ hàng đợi, yêu cầu đăng nhập lại). */
    suspend fun refreshTokens(failedToken: String?): String? = refreshMutex.withLock {
        val aid = effectiveAccountId() ?: return null
        val current = store.get("access:$aid")
        if (current != null && current != failedToken) return current
        val refresh = store.get("refresh:$aid") ?: return null
        when (val r = apiCall { api.get().refresh(RefreshRequest(refresh, store.deviceId)) }) {
            is ApiResult.Ok -> {
                store.put("access:$aid", r.value.accessToken)
                store.put("refresh:$aid", r.value.refreshToken)
                store.put("grant:$aid", ServerTime.parse(r.value.offlineGrantExpiresAt).toEpochMilli().toString())
                r.value.accessToken
            }
            is ApiResult.Http -> {
                if (r.status == 401 || r.status == 403) markExpired(r.problem?.code ?: ErrorCodes.SESSION_EXPIRED)
                null
            }
            else -> null
        }
    }

    fun markExpired(reason: String) {
        val account = when (val s = _state.value) {
            is SessionState.Active -> s.account
            is SessionState.ChooseWarehouse -> s.account
            else -> null
        }
        if (account == null) {
            // Công việc nền: chỉ hủy token truy cập; lần mở app sau sẽ thấy phiên hết hạn khi làm mới.
            effectiveAccountId()?.let { store.put("access:$it", null) }
            return
        }
        store.put("access:${account.id}", null)
        _state.value = SessionState.Expired(account, reason)
    }

    /** Đăng xuất: hủy phiên hiện tại và công việc gửi dưới phiên đó; giữ phiếu chưa đồng bộ cho đúng người đăng nhập lại. */
    suspend fun logout() {
        val aid = currentAccountId() ?: (_state.value as? SessionState.Expired)?.account?.id
        if (aid != null) {
            if (connectivity.current() && store.get("access:$aid") != null) runCatching { apiCall { api.get().logout() } }
            WorkManager.getInstance(context).cancelAllWorkByTag("account:$aid")
            store.put("access:$aid", null)
            store.put("refresh:$aid", null)
            store.put("grant:$aid", null)
            store.putPlain("logged_out:$aid", "1")
        }
        _state.value = SessionState.LoggedOut(store.getPlain(LAST_USERNAME))
    }

    fun goToLogin() {
        _state.value = SessionState.LoggedOut(store.getPlain(LAST_USERNAME))
    }

    fun grantExpiresAt(): Long? = currentAccountId()?.let { store.get("grant:$it")?.toLongOrNull() }

    companion object {
        private const val LAST_ACCOUNT = "last_account"
        private const val LAST_USERNAME = "last_username"
        const val MAX_PIN_FAILS = 5
        const val PIN_LOCK_MS = 5 * 60 * 1000L
    }
}
