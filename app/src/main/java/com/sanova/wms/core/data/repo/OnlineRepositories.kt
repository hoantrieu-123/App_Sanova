package com.sanova.wms.core.data.repo

import com.sanova.wms.core.data.db.KvCacheEntity
import com.sanova.wms.core.data.db.PendingReadEntity
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.net.ApiJson
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.BoxDetailDto
import com.sanova.wms.core.data.net.CreateLocationRequest
import com.sanova.wms.core.data.net.CreateShelfRequest
import com.sanova.wms.core.data.net.EventDto
import com.sanova.wms.core.data.net.LocationDto
import com.sanova.wms.core.data.net.LocationLabelDto
import com.sanova.wms.core.data.net.MarkAllReadRequest
import com.sanova.wms.core.data.net.MarkReadRequest
import com.sanova.wms.core.data.net.ReceiptDto
import com.sanova.wms.core.data.net.ReconciliationNote
import com.sanova.wms.core.data.net.ReconciliationRequest
import com.sanova.wms.core.data.net.ReconciliationRunDto
import com.sanova.wms.core.data.net.ReturnableIssueLineDto
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.net.SaveReconciliationRequest
import com.sanova.wms.core.data.net.ShelfDto
import com.sanova.wms.core.data.net.ShelfStockReportDto
import com.sanova.wms.core.data.net.UpdateLocationRequest
import com.sanova.wms.core.data.net.UpdateShelfRequest
import com.sanova.wms.core.data.net.apiCall
import com.sanova.wms.core.data.session.SessionManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/** Dữ liệu chỉ đọc kèm nguồn: máy chủ (mới tải) hoặc cache (mốc tải). Không có cache thì value = null (không phải 0). */
data class Cached<T>(val value: T?, val savedAt: Long?, val fromCache: Boolean, val error: String?)

@Singleton
class NotificationRepository @Inject constructor(
    private val db: SanovaDatabase,
    private val api: SanovaApi,
    private val session: SessionManager,
) {
    fun observe(aid: String, wid: String) = db.notifications().observe(aid, wid)
    fun forReceipt(aid: String, receiptId: String) = db.notifications().forReceipt(aid, receiptId)
    fun localEvents(aid: String, wid: String) = db.events().recent(aid, wid)

    suspend fun refresh(wid: String): PullResult {
        val aid = session.effectiveAccountId() ?: return PullResult.NotSignedIn
        flushReads(aid)
        return when (val r = apiCall { api.notifications(wid, null, 100) }) {
            is ApiResult.Ok -> {
                db.notifications().upsert(r.value.items.map { CatalogRepository.toNotification(aid, wid, it) })
                PullResult.Success
            }
            is ApiResult.Http -> PullResult.Failed(r.problem?.code ?: "HTTP_${r.status}")
            else -> PullResult.Offline
        }
    }

    suspend fun markRead(ids: List<String>) {
        val aid = session.effectiveAccountId() ?: return
        val now = System.currentTimeMillis()
        db.notifications().markRead(aid, ids, now)
        db.notifications().queueRead(ids.map { PendingReadEntity(it, aid, now) })
        flushReads(aid)
    }

    /** Đọc tất cả đến watermark rõ ràng (changeSeq lớn nhất đang hiển thị); sự kiện mới hơn vẫn chưa đọc. */
    suspend fun markAllRead(wid: String, upTo: Long) {
        val aid = session.effectiveAccountId() ?: return
        db.notifications().markAllRead(aid, wid, upTo, System.currentTimeMillis())
        apiCall { api.markAllRead(wid, MarkAllReadRequest(upTo)) }
    }

    private suspend fun flushReads(aid: String) {
        val pending = db.notifications().pendingReads(aid)
        if (pending.isEmpty()) return
        val ids = pending.map { it.eventId }
        if (apiCall { api.markRead(MarkReadRequest(ids)) } is ApiResult.Ok) db.notifications().clearPendingReads(ids)
    }
}

@Singleton
class OnlineRepository @Inject constructor(
    private val db: SanovaDatabase,
    private val api: SanovaApi,
    private val catalog: CatalogRepository,
) {
    private suspend fun <T> cached(key: String, serializer: KSerializer<T>, call: suspend () -> ApiResult<T>): Cached<T> {
        return when (val r = call()) {
            is ApiResult.Ok -> {
                val now = System.currentTimeMillis()
                db.kv().put(KvCacheEntity(key, ApiJson.encodeToString(serializer, r.value), now))
                Cached(r.value, now, false, null)
            }
            else -> {
                val error = when (r) {
                    is ApiResult.Http -> r.problem?.code ?: "HTTP_${r.status}"
                    else -> "OFFLINE"
                }
                val hit = db.kv().get(key)
                Cached(hit?.let { runCatching { ApiJson.decodeFromString(serializer, it.json) }.getOrNull() }, hit?.savedAt, hit != null, error)
            }
        }
    }

    suspend fun report(wid: String, from: String, to: String, productId: String?) =
        cached("report:$wid:$from:$to:${productId.orEmpty()}", ShelfStockReportDto.serializer()) { apiCall { api.report(wid, from, to, productId) } }

    suspend fun reportSources(wid: String, from: String, to: String, productId: String?) =
        cached("report-src:$wid:$from:$to:${productId.orEmpty()}", ListSerializer(ReceiptDto.serializer())) {
            when (val r = apiCall { api.reportSources(wid, from, to, productId) }) {
                is ApiResult.Ok -> ApiResult.Ok(r.value.items)
                is ApiResult.Http -> r
                is ApiResult.NotSent -> r
                is ApiResult.MaybeSent -> r
            }
        }

    suspend fun createRecon(wid: String, req: ReconciliationRequest): ApiResult<ReconciliationRunDto> {
        val r = apiCall { api.createRecon(wid, req) }
        if (r is ApiResult.Ok) db.kv().put(KvCacheEntity("recon:${r.value.id}", ApiJson.encodeToString(ReconciliationRunDto.serializer(), r.value), System.currentTimeMillis()))
        return r
    }

    suspend fun recon(id: String) = cached("recon:$id", ReconciliationRunDto.serializer()) { apiCall { api.recon(id) } }
    suspend fun recons(wid: String) = cached("recons:$wid", ListSerializer(ReconciliationRunDto.serializer())) { apiCall { api.recons(wid) } }

    suspend fun saveRecon(id: String, version: Int, notes: List<ReconciliationNote>): ApiResult<ReconciliationRunDto> {
        val r = apiCall { api.saveRecon(id, SaveReconciliationRequest(version, notes)) }
        if (r is ApiResult.Ok) db.kv().put(KvCacheEntity("recon:$id", ApiJson.encodeToString(ReconciliationRunDto.serializer(), r.value), System.currentTimeMillis()))
        return r
    }

    suspend fun serverPending(wid: String, from: String, to: String) =
        cached("server-pending:$wid:$from:$to", ListSerializer(ReceiptDto.serializer())) { apiCall { api.serverPending(wid, from, to) } }

    suspend fun createShelf(wid: String, code: String, name: String): ApiResult<ShelfDto> =
        apiCall { api.createShelf(wid, CreateShelfRequest(code, name)) }.also { if (it is ApiResult.Ok) catalog.pull(wid) }

    suspend fun updateShelf(wid: String, id: String, name: String, active: Boolean, version: Int): ApiResult<ShelfDto> =
        apiCall { api.updateShelf(id, UpdateShelfRequest(name, active, version)) }.also { if (it is ApiResult.Ok) catalog.pull(wid) }

    /** Xóa kệ (TL, online): máy chủ chặn kệ còn hàng hoặc đã có lịch sử; thành công thì tải thay đổi để gỡ kệ khỏi cache. */
    suspend fun deleteShelf(wid: String, id: String, version: Int): ApiResult<Unit> =
        apiCall { api.deleteShelf(id, version) }.also { if (it is ApiResult.Ok) catalog.pull(wid) }

    suspend fun createLocation(wid: String, shelfId: String, req: CreateLocationRequest): ApiResult<LocationDto> =
        apiCall { api.createLocation(shelfId, req) }.also { if (it is ApiResult.Ok) catalog.pull(wid) }

    suspend fun updateLocation(wid: String, id: String, req: UpdateLocationRequest): ApiResult<LocationDto> =
        apiCall { api.updateLocation(id, req) }.also { if (it is ApiResult.Ok) catalog.pull(wid) }

    suspend fun label(id: String) = cached("label:$id", LocationLabelDto.serializer()) { apiCall { api.label(id) } }

    suspend fun boxDetail(id: String) = cached("box:$id", BoxDetailDto.serializer()) { apiCall { api.box(id) } }

    suspend fun returnable(wid: String, boxCode: String): ApiResult<List<ReturnableIssueLineDto>> = apiCall { api.returnable(wid, boxCode, null) }

    suspend fun receiptEvents(serverReceiptId: String) =
        cached("events:$serverReceiptId", ListSerializer(EventDto.serializer())) { apiCall { api.receiptEvents(serverReceiptId) } }
}
