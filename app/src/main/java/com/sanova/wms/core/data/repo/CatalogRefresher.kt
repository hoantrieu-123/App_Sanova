package com.sanova.wms.core.data.repo

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Tải dữ liệu mới theo nút "Tải dữ liệu" (màn M007): cùng thao tác như trước — kéo danh mục/tồn rồi làm mới thông báo —
 * nhưng chạy ngoài vòng đời màn hình để người dùng có thể "Quay lại" trong khi tải.
 */
@Singleton
class CatalogRefresher @Inject constructor(
    private val catalog: CatalogRepository,
    private val notifications: NotificationRepository,
) {
    sealed interface State {
        data object Idle : State
        data object Running : State
        data object Done : State
        data class Failed(val code: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun start(wid: String) {
        if (_state.value == State.Running) return
        _state.value = State.Running
        scope.launch {
            _state.value = when (val r = catalog.pull(wid)) {
                PullResult.Success -> {
                    notifications.refresh(wid)
                    State.Done
                }
                PullResult.Offline -> State.Failed("OFFLINE")
                PullResult.NotSignedIn -> State.Failed("SESSION_EXPIRED")
                is PullResult.Failed -> State.Failed(r.code)
            }
        }
    }
}
