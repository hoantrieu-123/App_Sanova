package com.sanova.wms.core.presence

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Báo máy chủ "app đang mở" để web quản trị hiện thiết bị **Trực tuyến** (thẻ Thiết bị, trang Tiếp nhận).
 *
 * - Chỉ chạy khi app ở tiền cảnh (ProcessLifecycleOwner, gắn trong [com.sanova.wms.SanovaApp]), đã vào kho và có mạng.
 * - Gửi ngay khi app mở lại, sau đó mỗi 60 giây.
 * - Máy chủ coi là ngoại tuyến khi 3 phút không thấy phiên, hoặc ngay khi đăng xuất (Sanova.Api.Identity.Presence).
 * - Lỗi mạng bỏ qua, lần sau thử lại. Token hết hạn thì OkHttp tự làm mới như mọi request khác.
 */
@Singleton
class PresenceHeartbeat @Inject constructor(
    private val api: SanovaApi,
    private val session: SessionManager,
    private val connectivity: Connectivity,
) : DefaultLifecycleObserver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStart(owner: LifecycleOwner) {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                beat()
                delay(INTERVAL_MS)
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        job?.cancel()
        job = null
    }

    private suspend fun beat() {
        val active = session.active ?: return
        if (!connectivity.current() || !session.canSendFor(active.account.id)) return
        try {
            api.heartbeat()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Mất mạng, máy chủ bận…: lần sau thử lại.
        }
    }

    private companion object {
        const val INTERVAL_MS = 60_000L
    }
}
