package com.sanova.wms.core.data.repo

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sanova.wms.core.data.db.BoxEntity
import com.sanova.wms.core.data.db.OutboxEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.db.SyncBatchEntity
import com.sanova.wms.core.data.db.SyncBatchItemEntity
import com.sanova.wms.core.data.net.ApiJson
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.CancelOperationRequest
import com.sanova.wms.core.data.net.OperationError
import com.sanova.wms.core.data.net.ReceiptOperationRequest
import com.sanova.wms.core.data.net.ReceiptOperationResponse
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.net.apiCall
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BoxStates
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.ContainerKind
import com.sanova.wms.core.domain.ErrorCodes
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.core.domain.TransportState
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.builtins.ListSerializer

data class QueueItem(val receipt: ReceiptEntity, val outbox: OutboxEntity?)

enum class BatchOutcome { DONE, RETRY, STOP }

private sealed interface SendOutcome {
    data object Committed : SendOutcome
    data object Rejected : SendOutcome
    data object Waiting : SendOutcome
    data object Unknown : SendOutcome
    data object Blocked : SendOutcome
    data object SessionLost : SendOutcome
}

/**
 * Gửi phiếu NV đã CHỌN (không tự gửi mọi nháp/phiếu chờ). Một worker duy nhất cho mỗi tài khoản + kho.
 * Trạng thái SENDING được ghi bền vững TRƯỚC khi gọi mạng: tiến trình bị kill sẽ được phục hồi theo hướng xác minh.
 */
@Singleton
class SyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SanovaDatabase,
    private val api: SanovaApi,
    private val session: SessionManager,
    private val catalog: CatalogRepository,
    private val receipts: ReceiptRepository,
) {
    fun queue(aid: String, wid: String): Flow<List<QueueItem>> =
        combine(db.receipts().receipts(aid, wid), db.outbox().openFlow(aid, wid)) { rs, os ->
            rs.filter { it.source == "LOCAL" && (it.businessStatus == BusinessStatus.PENDING_SYNC.name || it.businessStatus == BusinessStatus.NEEDS_ACTION.name) }
                .map { r -> QueueItem(r, os.firstOrNull { it.receiptLocalId == r.localId }) }
        }

    fun batch(id: String) = db.syncBatches().batch(id)
    fun batchItems(id: String) = db.syncBatches().items(id)
    fun latestBatch(aid: String, wid: String) = db.syncBatches().latest(aid, wid)

    /** Phiếu cha chưa có kết quả mà không nằm trong lựa chọn: phải chọn cả chuỗi phụ thuộc. */
    suspend fun missingParents(localIds: List<String>): List<ReceiptEntity> {
        val selectedOps = localIds.mapNotNull { db.receipts().receiptNow(it)?.operationId }.toSet()
        val missing = LinkedHashMap<String, ReceiptEntity>()
        suspend fun visit(op: String) {
            val o = db.outbox().get(op) ?: return
            for (dep in o.dependsOn.split(',').filter { it.isNotBlank() }) {
                val parent = db.outbox().get(dep) ?: continue
                if (parent.finalResult != null) continue
                if (dep !in selectedOps) db.receipts().receiptNow(parent.receiptLocalId)?.let { missing[dep] = it }
                visit(dep)
            }
        }
        selectedOps.forEach { visit(it) }
        return missing.values.toList()
    }

    suspend fun startSync(localIds: List<String>, whenOnline: Boolean): String? {
        val s = session.active ?: return null
        val batchId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        db.withTransaction {
            val items = mutableListOf<SyncBatchItemEntity>()
            localIds.forEachIndexed { i, id ->
                val r = db.receipts().receiptNow(id) ?: return@forEachIndexed
                val o = r.operationId?.let { db.outbox().get(it) } ?: return@forEachIndexed
                if (o.finalResult != null) return@forEachIndexed
                val state = if (o.transportState == TransportState.UNKNOWN_RESULT.name) o.transportState else TransportState.READY.name
                db.outbox().upsert(o.copy(selectedForSync = true, autoSendWhenOnline = whenOnline, transportState = state))
                db.receipts().upsert(r.copy(transportState = state, updatedAt = now))
                items += SyncBatchItemEntity(batchId, id, i, null, null)
            }
            db.syncBatches().upsert(SyncBatchEntity(batchId, s.account.id, s.warehouse.warehouseId, now, null, items.size, 0, 0, 0, items.size, "RUNNING"))
            db.syncBatches().upsertItems(items)
        }
        enqueue(s.account.id, s.warehouse.warehouseId, batchId)
        return batchId
    }

    fun enqueue(aid: String, wid: String, batchId: String) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf("aid" to aid, "wid" to wid, "batch" to batchId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .addTag("account:$aid")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("sync:$aid:$wid", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Khởi động lại sau khi tiến trình bị kill khi đang gửi: không giả định request chưa gửi → Chờ xác minh. */
    suspend fun recoverInterrupted() = db.withTransaction {
        for (o in db.outbox().sending()) {
            db.outbox().upsert(o.copy(transportState = TransportState.UNKNOWN_RESULT.name, lastError = "PROCESS_INTERRUPTED"))
            db.receipts().receiptNow(o.receiptLocalId)?.let {
                db.receipts().upsert(it.copy(transportState = TransportState.UNKNOWN_RESULT.name, lastTransportError = "PROCESS_INTERRUPTED"))
            }
            receipts.event(o.receiptLocalId, LocalEvents.UNKNOWN_RESULT, "PROCESS_INTERRUPTED")
        }
    }

    suspend fun processBatch(aid: String, wid: String, batchId: String): BatchOutcome {
        if (!session.canSendFor(aid)) return BatchOutcome.STOP
        val selected = db.outbox().open(aid, wid).filter { it.selectedForSync }.sortedBy { it.createdAt }
        var transient = false
        var committedAny = false
        for (initial in selected) {
            val o = db.outbox().get(initial.operationId) ?: continue
            if (o.finalResult != null) continue
            val deps = o.dependsOn.split(',').filter { it.isNotBlank() }.map { db.outbox().get(it) }
            if (deps.any { it?.finalResult == "REJECTED" }) {
                mark(o, TransportState.BLOCKED, ErrorCodes.DEPENDENCY_REJECTED)
                recordItem(batchId, o.receiptLocalId, "BLOCKED", ErrorCodes.DEPENDENCY_REJECTED)
                continue
            }
            if (deps.any { it != null && it.finalResult == null }) {
                mark(o, TransportState.RETRY_WAIT, ErrorCodes.DEPENDENCY_NOT_COMMITTED)
                recordItem(batchId, o.receiptLocalId, "WAITING", ErrorCodes.DEPENDENCY_NOT_COMMITTED)
                transient = true
                continue
            }
            when (send(o)) {
                SendOutcome.Committed -> { committedAny = true; recordItem(batchId, o.receiptLocalId, "COMMITTED", null) }
                SendOutcome.Rejected -> recordItem(batchId, o.receiptLocalId, "REJECTED", null)
                SendOutcome.Waiting -> { transient = true; recordItem(batchId, o.receiptLocalId, "WAITING", null) }
                SendOutcome.Unknown -> { transient = true; recordItem(batchId, o.receiptLocalId, "UNKNOWN", null) }
                SendOutcome.Blocked -> recordItem(batchId, o.receiptLocalId, "BLOCKED", null)
                SendOutcome.SessionLost -> { finishBatch(batchId, "SESSION_EXPIRED"); return BatchOutcome.STOP }
            }
        }
        if (committedAny) {
            // Đã commit nhưng không tải được tồn mới: KHÔNG đảo trạng thái phiếu, chỉ đánh dấu riêng.
            val pulled = catalog.pull(wid)
            if (pulled !is PullResult.Success) {
                for (item in db.syncBatches().itemsNow(batchId).filter { it.result == "COMMITTED" }) {
                    db.receipts().receiptNow(item.receiptLocalId)?.let { db.receipts().upsert(it.copy(cacheRefreshFailed = true)) }
                }
            }
        }
        finishBatch(batchId, if (transient) "PARTIAL" else "DONE")
        return if (transient) BatchOutcome.RETRY else BatchOutcome.DONE
    }

    private suspend fun send(initial: OutboxEntity): SendOutcome {
        val now = System.currentTimeMillis()
        val wasUnknown = initial.transportState == TransportState.UNKNOWN_RESULT.name
        val o = initial.copy(transportState = TransportState.SENDING.name, attemptCount = initial.attemptCount + 1, lastAttemptAt = now)
        db.withTransaction {
            db.outbox().upsert(o)
            db.receipts().receiptNow(o.receiptLocalId)?.let {
                db.receipts().upsert(it.copy(transportState = TransportState.SENDING.name, sentAt = it.sentAt ?: now))
            }
        }
        receipts.event(o.receiptLocalId, LocalEvents.SENT)
        if (wasUnknown) {
            when (val v = apiCall { api.operationResult(o.operationId) }) {
                is ApiResult.Ok -> return finalize(o, v.value)
                is ApiResult.Http -> when (v.status) {
                    404 -> Unit // máy chủ chưa có kết quả: gửi lại đúng ID/payload cũ
                    401 -> { mark(o, TransportState.UNKNOWN_RESULT, ErrorCodes.SESSION_EXPIRED); return SendOutcome.SessionLost }
                    else -> { mark(o, TransportState.UNKNOWN_RESULT, v.problem?.code ?: "HTTP_${v.status}"); return SendOutcome.Unknown }
                }
                is ApiResult.NotSent, is ApiResult.MaybeSent -> { mark(o, TransportState.UNKNOWN_RESULT, "OFFLINE"); return SendOutcome.Unknown }
            }
        }
        val payload = ApiJson.decodeFromString(ReceiptOperationRequest.serializer(), o.payloadJson)
        return when (val r = apiCall { api.commit(payload) }) {
            is ApiResult.Ok -> finalize(o, r.value)
            is ApiResult.Http -> {
                val code = r.problem?.code ?: "HTTP_${r.status}"
                when {
                    r.status == 401 -> { mark(o, TransportState.READY, ErrorCodes.SESSION_EXPIRED); SendOutcome.SessionLost }
                    code == ErrorCodes.DEPENDENCY_NOT_COMMITTED -> { mark(o, TransportState.RETRY_WAIT, code); SendOutcome.Waiting }
                    code == ErrorCodes.DEPENDENCY_REJECTED -> { mark(o, TransportState.BLOCKED, code); SendOutcome.Blocked }
                    r.status == 400 -> {
                        // Payload không hợp lệ về cấu trúc: hủy có bảo đảm để có kết quả cuối cùng rồi cho lập bản thay thế.
                        when (val c = apiCall { api.cancel(o.operationId, CancelOperationRequest(o.warehouseId)) }) {
                            is ApiResult.Ok -> finalize(o, c.value.copy(errors = c.value.errors + OperationError(code, r.problem?.message ?: code)))
                            else -> { mark(o, TransportState.BLOCKED, code); SendOutcome.Blocked }
                        }
                    }
                    r.status == 403 || code == ErrorCodes.IDEMPOTENCY_PAYLOAD_MISMATCH -> { mark(o, TransportState.BLOCKED, code); SendOutcome.Blocked }
                    else -> { mark(o, TransportState.UNKNOWN_RESULT, code); SendOutcome.Unknown }
                }
            }
            is ApiResult.NotSent -> { mark(o, TransportState.RETRY_WAIT, r.reason); SendOutcome.Waiting }
            is ApiResult.MaybeSent -> {
                // Mất phản hồi sau khi gửi: Chờ xác minh, giữ nguyên ID/hash/payload; thử xác minh ngay một lần.
                mark(o, TransportState.UNKNOWN_RESULT, r.reason)
                receipts.event(o.receiptLocalId, LocalEvents.UNKNOWN_RESULT, r.reason)
                when (val v = apiCall { api.operationResult(o.operationId) }) {
                    is ApiResult.Ok -> finalize(db.outbox().get(o.operationId) ?: o, v.value)
                    else -> SendOutcome.Unknown
                }
            }
        }
    }

    /** Kiểm tra lại một phiếu Chờ xác minh (hành động của người dùng). */
    suspend fun verify(localId: String): String {
        val r = db.receipts().receiptNow(localId) ?: return "NOT_FOUND"
        val o = r.operationId?.let { db.outbox().get(it) } ?: return "NOT_FOUND"
        if (o.finalResult != null) return o.finalResult
        return when (val v = apiCall { api.operationResult(o.operationId) }) {
            is ApiResult.Ok -> { finalize(o, v.value); v.value.result }
            is ApiResult.Http -> if (v.status == 404) {
                // Chưa có kết quả: đưa vào hàng gửi lại cùng nội dung (idempotent).
                startSync(listOf(localId), whenOnline = false)
                "RESENT"
            } else v.problem?.code ?: "HTTP_${v.status}"
            else -> "OFFLINE"
        }
    }

    /** Hủy có bảo đảm cho phiếu Chờ xác minh/bị chặn: máy chủ lưu CANCELLED nếu chưa có kết quả; nếu đã commit thì trả COMMITTED. */
    suspend fun cancelGuaranteed(localId: String): String {
        val r = db.receipts().receiptNow(localId) ?: return "NOT_FOUND"
        val o = r.operationId?.let { db.outbox().get(it) } ?: return "NOT_FOUND"
        if (o.finalResult != null) return o.finalResult
        return when (val c = apiCall { api.cancel(o.operationId, CancelOperationRequest(o.warehouseId)) }) {
            is ApiResult.Ok -> { finalize(o, c.value); c.value.result }
            is ApiResult.Http -> c.problem?.code ?: "HTTP_${c.status}"
            else -> "OFFLINE"
        }
    }

    private suspend fun finalize(o: OutboxEntity, res: ReceiptOperationResponse): SendOutcome =
        if (res.result == "COMMITTED") { applyCommitted(o, res); SendOutcome.Committed } else { applyRejected(o, res); SendOutcome.Rejected }

    private suspend fun applyCommitted(o: OutboxEntity, res: ReceiptOperationResponse) = db.withTransaction {
        val now = System.currentTimeMillis()
        db.outbox().upsert(o.copy(finalResult = "COMMITTED", transportState = TransportState.DONE.name, selectedForSync = false, lastError = null))
        val r = db.receipts().receiptNow(o.receiptLocalId) ?: return@withTransaction
        db.receipts().upsert(r.copy(businessStatus = BusinessStatus.SYNCED.name, transportState = TransportState.DONE.name,
            serverNumber = res.serverDisplayNumber, serverReceiptId = res.receiptId, committedAt = parseInstant(res.committedAt) ?: now,
            serverReceivedAt = parseInstant(res.serverReceivedAt), errorsJson = null, lastTransportError = null, updatedAt = now))
        // Kết quả máy chủ đã xác nhận → cập nhật cache box ngay (feed sẽ ghi đè bằng dữ liệu đầy đủ).
        val lines = db.receipts().linesNow(o.receiptLocalId)
        val type = ReceiptType.fromWire(r.type)
        for (a in res.affectedBoxes) {
            val existing = db.catalog().box(a.boxId)
            val line = lines.firstOrNull { it.boxId == a.boxId || it.containerBoxId == a.boxId }
            val box = existing?.copy(state = a.state, locationId = a.locationId, onShelfPcs = a.onShelfPcs, version = a.version,
                lastOperationId = a.lastOperationId, updatedAt = now)
                ?: line?.let {
                    BoxEntity(a.boxId, r.warehouseId, a.boxCode, it.productId, it.productCode, it.batchId ?: "", it.receivedDate ?: r.businessDate,
                        it.externalBatchCode, it.shelvedDate ?: r.businessDate, it.packSize, a.state, a.locationId, a.onShelfPcs, a.version,
                        a.lastOperationId, it.sourceBoxId, now)
                }
            box?.let { db.catalog().upsertBoxes(listOf(it)) }
        }
        val deltas = HashMap<String, Int>()
        fun d(id: String?, v: Int) { if (id != null) deltas[id] = (deltas[id] ?: 0) + v }
        for (l in lines) when (type) {
            ReceiptType.INBOUND -> d(l.destLocationId, 1)
            ReceiptType.ISSUE -> d(l.sourceLocationId, -1)
            ReceiptType.TRANSFER -> { d(l.sourceLocationId, -1); d(l.destLocationId, 1) }
            ReceiptType.RETURN -> if (l.containerKind != ContainerKind.EXISTING.name) d(l.destLocationId, 1)
        }
        if (deltas.isNotEmpty()) {
            val locs = db.catalog().locationsNow(r.warehouseId).filter { it.id in deltas }
            db.catalog().upsertLocations(locs.map { it.copy(occupiedSlots = (it.occupiedSlots + (deltas[it.id] ?: 0)).coerceAtLeast(0)) })
        }
        if (type == ReceiptType.ISSUE) {
            // Box đã giao cho bộ phận: không còn là hàng sẵn sàng trên kệ.
            lines.mapNotNull { it.boxId }.forEach { id -> db.catalog().box(id)?.let { if (it.state != BoxStates.ISSUED) db.catalog().upsertBoxes(listOf(it.copy(state = BoxStates.ISSUED, locationId = null, onShelfPcs = 0))) } }
        }
        receipts.event(o.receiptLocalId, LocalEvents.SYNCED, res.serverDisplayNumber)
    }

    private suspend fun applyRejected(o: OutboxEntity, res: ReceiptOperationResponse) = db.withTransaction {
        val now = System.currentTimeMillis()
        db.outbox().upsert(o.copy(finalResult = "REJECTED", transportState = TransportState.DONE.name, selectedForSync = false))
        val r = db.receipts().receiptNow(o.receiptLocalId) ?: return@withTransaction
        val errors = ApiJson.encodeToString(ListSerializer(OperationError.serializer()), res.errors)
        db.receipts().upsert(r.copy(businessStatus = BusinessStatus.NEEDS_ACTION.name, transportState = TransportState.DONE.name,
            serverReceiptId = res.receiptId, serverReceivedAt = parseInstant(res.serverReceivedAt), errorsJson = errors, updatedAt = now))
        val lines = db.receipts().linesNow(o.receiptLocalId)
        db.receipts().upsertLines(lines.map { l ->
            val e = res.errors.firstOrNull { it.lineId == l.lineId }
            l.copy(errorCode = e?.code, errorMessage = e?.message)
        })
        val cancelled = res.errors.any { it.code == ErrorCodes.CANCELLED_BY_OWNER }
        receipts.event(o.receiptLocalId, if (cancelled) LocalEvents.CANCELLED else LocalEvents.REJECTED, res.errors.firstOrNull()?.code)
    }

    private suspend fun mark(o: OutboxEntity, state: TransportState, error: String?) = db.withTransaction {
        db.outbox().upsert(o.copy(transportState = state.name, lastError = error))
        db.receipts().receiptNow(o.receiptLocalId)?.let { db.receipts().upsert(it.copy(transportState = state.name, lastTransportError = error)) }
        if (state == TransportState.RETRY_WAIT && error == ErrorCodes.DEPENDENCY_NOT_COMMITTED) receipts.event(o.receiptLocalId, LocalEvents.WAITING_DEPENDENCY)
    }

    private suspend fun recordItem(batchId: String, localId: String, result: String, message: String?) {
        val items = db.syncBatches().itemsNow(batchId)
        val existing = items.firstOrNull { it.receiptLocalId == localId }
        db.syncBatches().upsertItems(listOf(existing?.copy(result = result, message = message)
            ?: SyncBatchItemEntity(batchId, localId, items.size, result, message)))
        val all = db.syncBatches().itemsNow(batchId)
        db.syncBatches().batchNow(batchId)?.let { b ->
            db.syncBatches().upsert(b.copy(committed = all.count { it.result == "COMMITTED" }, needsAction = all.count { it.result == "REJECTED" || it.result == "BLOCKED" },
                unknown = all.count { it.result == "UNKNOWN" }, waiting = all.count { it.result == null || it.result == "WAITING" }))
        }
    }

    private suspend fun finishBatch(batchId: String, state: String) {
        db.syncBatches().batchNow(batchId)?.let { db.syncBatches().upsert(it.copy(finishedAt = System.currentTimeMillis(), state = state)) }
    }
}

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: SyncRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val aid = inputData.getString("aid") ?: return Result.failure()
        val wid = inputData.getString("wid") ?: return Result.failure()
        val batch = inputData.getString("batch") ?: return Result.failure()
        return when (sync.processBatch(aid, wid, batch)) {
            BatchOutcome.DONE -> Result.success()
            BatchOutcome.STOP -> Result.failure()
            BatchOutcome.RETRY -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
        }
    }

    private companion object { const val MAX_ATTEMPTS = 6 }
}
