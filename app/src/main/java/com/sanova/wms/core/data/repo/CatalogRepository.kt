package com.sanova.wms.core.data.repo

import androidx.room.withTransaction
import com.sanova.wms.core.data.db.BoxEntity
import com.sanova.wms.core.data.db.DepartmentEntity
import com.sanova.wms.core.data.db.IssueLineEntity
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.NotificationEntity
import com.sanova.wms.core.data.db.ProductEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.db.ShelfEntity
import com.sanova.wms.core.data.db.SyncCursorEntity
import com.sanova.wms.core.data.net.ApiJson
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.ChangesResponse
import com.sanova.wms.core.data.net.EventDto
import com.sanova.wms.core.data.net.OperationError
import com.sanova.wms.core.data.net.ReceiptDto
import com.sanova.wms.core.data.net.SanovaApi
import com.sanova.wms.core.data.net.apiCall
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.Projection
import com.sanova.wms.core.domain.ProjectionEngine
import com.sanova.wms.core.domain.TransportState
import com.sanova.wms.core.domain.ServerTime
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.serialization.builtins.ListSerializer

sealed interface PullResult {
    data object Success : PullResult
    data object Offline : PullResult
    data object NotSignedIn : PullResult
    data class Failed(val code: String) : PullResult
}

fun parseInstant(value: String?): Long? = ServerTime.parseOrNull(value)?.toEpochMilli()

/**
 * Cache đã xác nhận + kéo thay đổi theo cursor. Mỗi trang được áp dụng trong một transaction Room:
 * UI không thấy nửa danh mục mới với nửa số dư cũ.
 */
@Singleton
class CatalogRepository @Inject constructor(
    private val db: SanovaDatabase,
    private val api: SanovaApi,
    private val session: SessionManager,
) {
    fun products() = db.catalog().products()
    fun departments(wid: String) = db.catalog().departments(wid)
    fun shelves(wid: String) = db.catalog().shelves(wid)
    fun locations(wid: String) = db.catalog().locations(wid)
    fun boxes(wid: String) = db.catalog().boxes(wid)
    fun issueLines(wid: String) = db.catalog().issueLines(wid)
    fun cursor(wid: String) = db.catalog().cursorFlow(wid)

    /** Projection dùng chung theo tài khoản + kho; tính ở luồng nền. */
    private val projectionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val projections = ConcurrentHashMap<String, Flow<Projection>>()

    /**
     * Projection dự kiến: cache xác nhận + phiếu chờ của tài khoản trên máy này. Tính trên Dispatchers.Default (không chặn luồng giao diện)
     * và chia sẻ cho mọi màn đang mở: mở màn mới dùng ngay kết quả đã có thay vì tính lại; ngừng 5 giây sau khi không còn màn nào dùng.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun projection(accountId: String, wid: String): Flow<Projection> = projections.getOrPut("$accountId|$wid") {
        combine(db.catalog().boxes(wid), db.catalog().locations(wid), db.receipts().pending(accountId, wid)) { boxes, locations, pending ->
            Triple(boxes, locations, pending)
        }.flatMapLatest { (boxes, locations, pending) ->
            val lines = if (pending.isEmpty()) emptyList() else db.receipts().linesFor(pending.map { it.localId })
            val byReceipt = lines.groupBy { it.receiptLocalId }
            val grouped = pending.map { r -> r to (byReceipt[r.localId] ?: emptyList()).sortedBy { it.lineNo } }
            flowOf(ProjectionEngine.compute(boxes, locations, grouped))
        }.flowOn(Dispatchers.Default)
            .shareIn(projectionScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0), replay = 1)
    }

    suspend fun pull(wid: String): PullResult {
        val aid = session.effectiveAccountId() ?: return PullResult.NotSignedIn
        var cursor = db.catalog().cursor(wid)?.cursor ?: 0L
        val now = System.currentTimeMillis()
        repeat(MAX_PAGES) {
            when (val r = apiCall { api.changes(wid, cursor) }) {
                is ApiResult.Ok -> {
                    applyPage(aid, wid, r.value)
                    cursor = r.value.cursor
                    if (!r.value.hasMore) return PullResult.Success
                }
                is ApiResult.Http -> {
                    recordFailure(wid, cursor, now, r.problem?.code ?: "HTTP_${r.status}")
                    return PullResult.Failed(r.problem?.code ?: "HTTP_${r.status}")
                }
                is ApiResult.NotSent, is ApiResult.MaybeSent -> {
                    recordFailure(wid, cursor, now, "OFFLINE")
                    return PullResult.Offline
                }
            }
        }
        return PullResult.Success
    }

    private suspend fun recordFailure(wid: String, cursor: Long, at: Long, error: String) {
        val prev = db.catalog().cursor(wid)
        db.catalog().upsertCursor(SyncCursorEntity(wid, prev?.cursor ?: cursor, prev?.lastSuccessAt, at, error))
    }

    private suspend fun applyPage(aid: String, wid: String, page: ChangesResponse) = db.withTransaction {
        val c = db.catalog()
        if (page.reset) {
            c.clearBoxes(wid); c.clearIssueLines(wid); c.clearLocations(wid); c.clearShelves(wid)
        }
        c.upsertProducts(page.products.map {
            ProductEntity(it.id, it.canonicalCode, it.name, it.boxPrefix, it.shortCode, it.defaultPackSize, it.active, it.sortOrder, it.aliases.joinToString(","))
        })
        if (page.products.isNotEmpty()) c.deleteProductsNotIn(page.products.map { it.id })
        c.clearDepartments(wid)
        c.upsertDepartments(page.departments.map { DepartmentEntity(it.id, wid, it.code, it.name, it.kind, it.active) })
        c.upsertShelves(page.shelves.map { ShelfEntity(it.id, wid, it.code, it.name, it.active, it.version) })
        c.upsertLocations(page.locations.map {
            LocationEntity(it.id, wid, it.shelfId, it.shelfCode, it.tierCode, it.tierName, it.code, it.capacitySlots, it.occupiedSlots,
                it.active, it.version, it.sortOrder, it.allowedProductIds.joinToString(","))
        })
        // Kệ/vị trí đã xóa trên máy chủ (chỉ kệ chưa từng có lịch sử nên không còn box hay phiếu trỏ tới).
        if (page.deletedLocationIds.isNotEmpty()) c.deleteLocations(page.deletedLocationIds)
        if (page.deletedShelfIds.isNotEmpty()) c.deleteShelves(page.deletedShelfIds)
        if (page.deletedBoxIds.isNotEmpty()) c.deleteBoxes(page.deletedBoxIds)
        c.upsertBoxes(page.boxes.map {
            BoxEntity(it.id, wid, it.boxCode, it.productId, it.productCode, it.batchId, it.receivedDate, it.externalBatchCode, it.shelvedDate,
                it.packSize, it.state, it.locationId, it.onShelfPcs, it.version, it.lastOperationId, it.sourceBoxId, parseInstant(it.updatedAt) ?: 0)
        })
        c.upsertIssueLines(page.issueLines.map {
            IssueLineEntity(it.issueLineId, wid, it.receiptId, it.receiptNumber, it.issueDate, it.boxId, it.boxCode, it.productId, it.departmentId,
                it.packSize, it.issuedPcs, it.returnedPcs)
        })
        page.receipts.forEach { mergeServerReceipt(aid, it) }
        if (page.deletedReceiptIds.isNotEmpty()) removeDeletedReceipts(page.deletedReceiptIds)
        db.notifications().upsert(page.events.map { toNotification(aid, wid, it) })
        c.upsertCursor(SyncCursorEntity(wid, page.cursor, System.currentTimeMillis(), System.currentTimeMillis(), null))
    }

    /** Phiếu quản trị đã xóa trên máy chủ: gỡ bản trên máy (kể cả bản do máy này lập), dòng, hàng đợi gửi, thông báo, dòng xuất. */
    private suspend fun removeDeletedReceipts(serverIds: List<String>) {
        val r = db.receipts()
        val localIds = r.localIdsByServerIds(serverIds)
        localIds.forEach { r.deleteLines(it); r.deleteGroups(it); r.delete(it) }
        if (localIds.isNotEmpty()) {
            db.outbox().deleteForReceipts(localIds)
            db.events().deleteForReceipts(localIds)
        }
        db.notifications().deleteForReceipts(serverIds)
        db.catalog().deleteIssueLinesOfReceipts(serverIds)
    }

    /** Gộp phiếu máy chủ vào bản cục bộ cùng clientReceiptId (cùng operation) hoặc lưu thành bản sao chỉ đọc. */
    suspend fun mergeServerReceipt(aid: String, dto: ReceiptDto) {
        val r = db.receipts()
        val now = System.currentTimeMillis()
        val status = if (dto.status == "SYNCED") BusinessStatus.SYNCED else BusinessStatus.NEEDS_ACTION
        val errors = if (dto.errors.isEmpty()) null else ApiJson.encodeToString(ListSerializer(OperationError.serializer()), dto.errors)
        val local = r.byClientId(aid, dto.clientReceiptId)
        if (local != null && local.source == "LOCAL") {
            if (local.operationId != dto.operationId) return
            if (local.businessStatus == BusinessStatus.SYNCED.name && status == BusinessStatus.SYNCED) {
                if (local.serverNumber == null) r.upsert(local.copy(serverNumber = dto.serverDisplayNumber, serverReceiptId = dto.id))
                return
            }
            r.upsert(local.copy(businessStatus = status.name, transportState = TransportState.DONE.name, serverNumber = dto.serverDisplayNumber,
                serverReceiptId = dto.id, committedAt = parseInstant(dto.committedAt), serverReceivedAt = parseInstant(dto.serverReceivedAt),
                errorsJson = errors ?: local.errorsJson, updatedAt = now))
            db.outbox().get(dto.operationId)?.let { o ->
                if (o.finalResult == null) db.outbox().upsert(o.copy(finalResult = if (status == BusinessStatus.SYNCED) "COMMITTED" else "REJECTED",
                    transportState = TransportState.DONE.name))
            }
            return
        }
        val localId = local?.localId ?: "srv-${dto.id}"
        r.upsert(ReceiptEntity(
            localId = localId, ownerAccountId = aid, warehouseId = dto.warehouseId, clientReceiptId = dto.clientReceiptId, source = "SERVER",
            type = dto.type, businessStatus = status.name, transportState = TransportState.DONE.name, localNumber = dto.localDisplayNumber,
            serverNumber = dto.serverDisplayNumber, serverReceiptId = dto.id, creatorId = dto.creatorId, creatorName = dto.creatorName,
            businessDate = dto.businessDate, createdAt = parseInstant(dto.clientCreatedAt) ?: now, savedAt = parseInstant(dto.clientCreatedAt),
            sentAt = parseInstant(dto.serverReceivedAt), committedAt = parseInstant(dto.committedAt), serverReceivedAt = parseInstant(dto.serverReceivedAt),
            departmentId = dto.departmentId, reason = dto.reason, note = dto.note, eligibilityConfirmed = dto.type == "RETURN", totalPcs = dto.totalPcs,
            lineCount = dto.lineCount, operationId = dto.operationId, replacesOperationId = dto.replacesOperationId, replacesLocalId = null,
            replacedByLocalId = null, errorsJson = errors, lastTransportError = null, cacheRefreshFailed = false, updatedAt = now,
        ))
        dto.lines?.let { lines ->
            r.deleteLines(localId)
            r.upsertLines(lines.map { l ->
                val err = dto.errors.firstOrNull { it.lineId == l.clientLineId }
                ReceiptLineEntity(
                    lineId = "srv-${if (l.id == ZERO_GUID) l.clientLineId else l.id}", receiptLocalId = localId, groupId = l.groupId, lineNo = l.lineNo,
                    productId = l.productId, productCode = l.productCode, boxId = l.boxId, boxCode = l.boxCode, batchId = l.batchId,
                    receivedDate = l.receivedDate, externalBatchCode = null, shelvedDate = l.shelvedDate, sourceLocationId = l.sourceLocationId,
                    sourceLocationCode = l.sourceLocationCode, destLocationId = l.destinationLocationId, destLocationCode = l.destinationLocationCode,
                    packSize = l.packSize, actualPcs = l.actualPcs, returnMode = l.returnMode, originalIssueLineId = l.originalIssueLineId,
                    sourceBoxId = l.sourceBoxId, containerKind = l.containerKind, containerBoxId = null, newBoxCode = null, boxVersion = null,
                    afterOperationId = null, note = l.note, errorCode = err?.code, errorMessage = err?.message,
                )
            })
        }
    }

    companion object {
        private const val MAX_PAGES = 50
        private const val ZERO_GUID = "00000000-0000-0000-0000-000000000000"

        fun toNotification(viewer: String, wid: String, e: EventDto) = NotificationEntity(
            viewerAccountId = viewer, eventId = e.id, warehouseId = wid, receiptId = e.receiptId, operationId = e.operationId, eventType = e.eventType,
            statusVersion = e.statusVersion, receiptType = e.receiptType, receiptNumber = e.receiptNumber, creatorId = e.creatorId,
            creatorName = e.creatorName, summaryCode = e.summaryCode, summary = e.summary, totalPcs = e.totalPcs,
            serverAt = parseInstant(e.serverAt) ?: 0, clientReportedAt = parseInstant(e.clientReportedAt), readAt = parseInstant(e.readAt),
            changeSeq = e.changeSeq,
        )
    }
}
