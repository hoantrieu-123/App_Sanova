package com.sanova.wms.core.data.repo

import androidx.room.withTransaction
import com.sanova.wms.core.data.db.InboundGroupEntity
import com.sanova.wms.core.data.db.LocalEventEntity
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.OutboxEntity
import com.sanova.wms.core.data.db.ProductEntity
import com.sanova.wms.core.data.db.ReceiptEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import com.sanova.wms.core.data.db.SanovaDatabase
import com.sanova.wms.core.data.net.ApiJson
import com.sanova.wms.core.data.net.BatchRequest
import com.sanova.wms.core.data.net.LinePrecondition
import com.sanova.wms.core.data.net.ReceiptLineRequest
import com.sanova.wms.core.data.net.ReceiptOperationRequest
import com.sanova.wms.core.data.net.ReturnContainerRequest
import com.sanova.wms.core.data.session.SecureStore
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BoxCode
import com.sanova.wms.core.domain.BusinessCalendar
import com.sanova.wms.core.domain.BusinessStatus
import com.sanova.wms.core.domain.ContainerKind
import com.sanova.wms.core.domain.Limits
import com.sanova.wms.core.domain.ProjectedBox
import com.sanova.wms.core.domain.Projection
import com.sanova.wms.core.domain.ReceiptType
import com.sanova.wms.core.domain.TransportState
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Lỗi kiểm tra cục bộ, đưa về đúng trường/dòng. Máy chủ vẫn kiểm tra lại khi commit. */
data class Issue(val code: String, val field: String? = null, val lineId: String? = null, val params: Map<String, String> = emptyMap())

sealed interface CompleteResult {
    data class Saved(val localId: String) : CompleteResult
    data class Invalid(val issues: List<Issue>) : CompleteResult
}

object LocalEvents {
    const val CREATED = "CREATED"
    const val SAVED_ON_DEVICE = "SAVED_ON_DEVICE"
    const val REVERTED_TO_DRAFT = "REVERTED_TO_DRAFT"
    const val SENT = "SENT"
    const val UNKNOWN_RESULT = "UNKNOWN_RESULT"
    const val SYNCED = "SYNCED"
    const val REJECTED = "REJECTED"
    const val WAITING_DEPENDENCY = "WAITING_DEPENDENCY"
    const val CANCELLED = "CANCELLED"
    const val REPLACEMENT_CREATED = "REPLACEMENT_CREATED"
}

@Singleton
class ReceiptRepository @Inject constructor(
    private val db: SanovaDatabase,
    private val session: SessionManager,
    private val store: SecureStore,
) {
    private val dayFormat = DateTimeFormatter.ofPattern("ddMM")

    fun receipts(aid: String, wid: String): Flow<List<ReceiptEntity>> = db.receipts().receipts(aid, wid)
    fun receipt(localId: String) = db.receipts().receipt(localId)
    fun lines(localId: String) = db.receipts().lines(localId)
    fun groups(localId: String) = db.receipts().groups(localId)
    fun localEvents(localId: String) = db.events().forReceipt(localId)
    suspend fun receiptNow(localId: String) = db.receipts().receiptNow(localId)
    suspend fun linesNow(localId: String) = db.receipts().linesNow(localId)
    suspend fun groupsNow(localId: String) = db.receipts().groupsNow(localId)

    suspend fun createDraft(type: ReceiptType): String {
        val s = session.active ?: error("No active session")
        val today = BusinessCalendar.today(s.warehouse.timeZone)
        val seq = store.nextLocalSequence(today.toString())
        // Số tạm gắn mã thiết bị → không trùng khi nhiều máy cùng lập phiếu ngoại tuyến.
        val number = "${type.prefix}-${today.format(dayFormat)}-${store.deviceTag}${seq.toString().padStart(2, '0')}"
        val localId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        db.receipts().upsert(ReceiptEntity(
            localId = localId, ownerAccountId = s.account.id, warehouseId = s.warehouse.warehouseId, clientReceiptId = UUID.randomUUID().toString(),
            source = "LOCAL", type = type.wire, businessStatus = BusinessStatus.DRAFT.name, transportState = TransportState.NONE.name,
            localNumber = number, serverNumber = null, serverReceiptId = null, creatorId = s.account.id, creatorName = s.account.displayName,
            businessDate = today.toString(), createdAt = now, savedAt = null, sentAt = null, committedAt = null, serverReceivedAt = null,
            departmentId = null, reason = "", note = null, eligibilityConfirmed = false, totalPcs = 0, lineCount = 0, operationId = null,
            replacesOperationId = null, replacesLocalId = null, replacedByLocalId = null, errorsJson = null, lastTransportError = null,
            cacheRefreshFailed = false, updatedAt = now,
        ))
        event(localId, LocalEvents.CREATED)
        return localId
    }

    suspend fun updateDraft(localId: String, f: (ReceiptEntity) -> ReceiptEntity) {
        val r = db.receipts().receiptNow(localId) ?: return
        if (r.businessStatus != BusinessStatus.DRAFT.name) return
        db.receipts().upsert(f(r).copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteDraft(localId: String): Boolean = db.withTransaction {
        val r = db.receipts().receiptNow(localId) ?: return@withTransaction false
        if (r.businessStatus != BusinessStatus.DRAFT.name) return@withTransaction false
        db.receipts().deleteLines(localId)
        db.receipts().deleteGroups(localId)
        db.receipts().delete(localId)
        true
    }

    // ------------------------------------------------------------------ nhập kho: nhóm và dòng

    suspend fun upsertGroup(g: InboundGroupEntity) = db.receipts().upsertGroup(g)

    /**
     * Sinh lại thay thế các dòng của đúng nhóm; dòng lẻ thêm tay của nhóm được giữ (loose=true trong ghi chú kỹ thuật).
     * [placement] là vị trí của từng mã theo thứ tự: cùng một tầng, hoặc chia lần lượt các tầng khi chọn "Tất cả".
     */
    suspend fun generateGroup(localId: String, group: InboundGroupEntity, codes: List<BoxCode>, product: ProductEntity, placement: List<LocationEntity>) =
        db.withTransaction {
            require(placement.size == codes.size) { "placement must match codes" }
            val existing = db.receipts().linesNow(localId)
            val keep = existing.filter { it.groupId != group.groupId }
            db.receipts().deleteGroupLines(localId, group.groupId)
            var no = (keep.maxOfOrNull { it.lineNo } ?: 0)
            val lines = codes.mapIndexed { i, code ->
                val location = placement[i]
                ReceiptLineEntity(
                    lineId = UUID.randomUUID().toString(), receiptLocalId = localId, groupId = group.groupId, lineNo = ++no,
                    productId = product.id, productCode = product.canonicalCode, boxId = UUID.randomUUID().toString(), boxCode = code.value,
                    batchId = group.batchId, receivedDate = group.receivedDate, externalBatchCode = group.externalBatchCode, shelvedDate = group.shelvedDate,
                    sourceLocationId = null, sourceLocationCode = null, destLocationId = location.id, destLocationCode = location.code,
                    packSize = group.packSize ?: product.defaultPackSize, actualPcs = group.packSize ?: product.defaultPackSize, returnMode = null,
                    originalIssueLineId = null, sourceBoxId = null, containerKind = null, containerBoxId = null, newBoxCode = null, boxVersion = null,
                    afterOperationId = null, note = null, errorCode = null, errorMessage = null,
                )
            }
            db.receipts().upsertLines(lines)
            db.receipts().upsertGroup(group.copy(generated = true))
            refreshTotals(localId)
        }

    /** Dòng lẻ: một container riêng có PCS thực tế (không nhân PCS lẻ vào mọi box). */
    suspend fun addLooseLine(localId: String, group: InboundGroupEntity, product: ProductEntity, location: LocationEntity, code: BoxCode, pcs: Int,
        packSize: Int, note: String?) = db.withTransaction {
        val no = (db.receipts().linesNow(localId).maxOfOrNull { it.lineNo } ?: 0) + 1
        db.receipts().upsertLines(listOf(ReceiptLineEntity(
            lineId = UUID.randomUUID().toString(), receiptLocalId = localId, groupId = group.groupId, lineNo = no, productId = product.id,
            productCode = product.canonicalCode, boxId = UUID.randomUUID().toString(), boxCode = code.value, batchId = group.batchId,
            receivedDate = group.receivedDate, externalBatchCode = group.externalBatchCode, shelvedDate = group.shelvedDate, sourceLocationId = null,
            sourceLocationCode = null, destLocationId = location.id, destLocationCode = location.code, packSize = packSize, actualPcs = pcs,
            returnMode = null, originalIssueLineId = null, sourceBoxId = null, containerKind = null, containerBoxId = null, newBoxCode = null,
            boxVersion = null, afterOperationId = null, note = note?.takeIf { it.isNotBlank() }, errorCode = null, errorMessage = null,
        )))
        refreshTotals(localId)
    }

    suspend fun updateLine(localId: String, lineId: String, actualPcs: Int, note: String?) = db.withTransaction {
        val line = db.receipts().linesNow(localId).firstOrNull { it.lineId == lineId } ?: return@withTransaction
        db.receipts().upsertLines(listOf(line.copy(actualPcs = actualPcs, note = note?.takeIf { it.isNotBlank() })))
        refreshTotals(localId)
    }

    suspend fun deleteLines(localId: String, ids: List<String>) = db.withTransaction {
        db.receipts().deleteLinesById(ids)
        refreshTotals(localId)
    }

    suspend fun deleteGroup(localId: String, groupId: String) = db.withTransaction {
        db.receipts().deleteGroupLines(localId, groupId)
        db.receipts().deleteGroup(groupId)
        refreshTotals(localId)
    }

    // ------------------------------------------------------------------ xuất/điều chuyển: box thực đã chọn

    suspend fun setBoxes(localId: String, boxes: List<ProjectedBox>, locations: Map<String, LocationEntity>, destination: LocationEntity?) =
        db.withTransaction {
            db.receipts().deleteLines(localId)
            db.receipts().upsertLines(boxes.mapIndexed { i, pb ->
                val b = pb.box
                val src = b.locationId?.let { locations[it] }
                ReceiptLineEntity(
                    lineId = UUID.randomUUID().toString(), receiptLocalId = localId, groupId = null, lineNo = i + 1, productId = b.productId,
                    productCode = b.productCode, boxId = b.id, boxCode = b.boxCode, batchId = b.batchId, receivedDate = b.receivedDate,
                    externalBatchCode = b.externalBatchCode, shelvedDate = b.shelvedDate, sourceLocationId = b.locationId, sourceLocationCode = src?.code,
                    destLocationId = destination?.id, destLocationCode = destination?.code, packSize = b.packSize, actualPcs = b.onShelfPcs,
                    returnMode = null, originalIssueLineId = null, sourceBoxId = null, containerKind = null, containerBoxId = null, newBoxCode = null,
                    // Precondition: phiên bản đã xác nhận, hoặc operation cha khi box chỉ là dự kiến sau phiếu chờ.
                    boxVersion = if (pb.isProjected) null else b.version,
                    afterOperationId = if (pb.isProjected) pb.pendingOperationId else null,
                    note = null, errorCode = null, errorMessage = null,
                )
            })
            refreshTotals(localId)
        }

    suspend fun setDestination(localId: String, destination: LocationEntity) = db.withTransaction {
        val lines = db.receipts().linesNow(localId)
        db.receipts().upsertLines(lines.map { it.copy(destLocationId = destination.id, destLocationCode = destination.code) })
    }

    // ------------------------------------------------------------------ hoàn hàng

    /** Ghi (thêm hoặc ghi đè theo lineId) dòng hoàn đang soạn trên form; giữ số thứ tự dòng cũ khi ghi đè. */
    suspend fun saveReturnLine(localId: String, line: ReceiptLineEntity) = db.withTransaction {
        val existing = db.receipts().linesNow(localId)
        val no = existing.firstOrNull { it.lineId == line.lineId }?.lineNo ?: ((existing.maxOfOrNull { it.lineNo } ?: 0) + 1)
        db.receipts().upsertLines(listOf(line.copy(receiptLocalId = localId, lineNo = no)))
        refreshTotals(localId)
    }

    private suspend fun refreshTotals(localId: String) {
        val r = db.receipts().receiptNow(localId) ?: return
        val lines = db.receipts().linesNow(localId)
        db.receipts().upsert(r.copy(totalPcs = lines.sumOf { it.actualPcs }, lineCount = lines.size, updatedAt = System.currentTimeMillis()))
    }

    // ------------------------------------------------------------------ hoàn tất → chờ đồng bộ

    fun validate(r: ReceiptEntity, lines: List<ReceiptLineEntity>, projection: Projection, locations: Map<String, LocationEntity>, today: LocalDate): List<Issue> {
        val issues = mutableListOf<Issue>()
        val type = ReceiptType.fromWire(r.type)
        if (lines.isEmpty()) issues += Issue("LINES_REQUIRED")
        if (lines.size > Limits.MAX_LINES_PER_RECEIPT) issues += Issue("TOO_MANY_LINES", params = mapOf("max" to "${Limits.MAX_LINES_PER_RECEIPT}"))
        if (r.reason.isBlank() && type != ReceiptType.INBOUND) issues += Issue("REASON_REQUIRED", "reason")
        if (LocalDate.parse(r.businessDate) > today) issues += Issue("INVALID_BUSINESS_DATE", "businessDate")
        if ((type == ReceiptType.ISSUE || type == ReceiptType.RETURN) && r.departmentId == null) issues += Issue("DEPARTMENT_REQUIRED", "departmentId")
        if (type == ReceiptType.RETURN && !r.eligibilityConfirmed) issues += Issue("QUALITY_CONFIRMATION_REQUIRED", "eligibilityConfirmed")
        val seen = HashSet<String>()
        val slots = HashMap<String, Int>()
        for (l in lines) {
            if (l.actualPcs <= 0) issues += Issue("INVALID_QUANTITY", "actualPcs", l.lineId)
            when (type) {
                ReceiptType.INBOUND -> {
                    if (!seen.add(l.boxCode)) issues += Issue("DUPLICATE_BOX_IN_RECEIPT", "boxCode", l.lineId, mapOf("code" to l.boxCode))
                    val existing = projection.byCode(l.boxCode)
                    if (existing != null && existing.box.id != l.boxId) issues += Issue("BOX_CODE_EXISTS", "boxCode", l.lineId, mapOf("code" to l.boxCode))
                    if (l.actualPcs > l.packSize) issues += Issue("PCS_EXCEEDS_PACK_SIZE", "actualPcs", l.lineId)
                    l.destLocationId?.let { slots[it] = (slots[it] ?: 0) + 1 }
                }
                ReceiptType.ISSUE, ReceiptType.TRANSFER -> {
                    val pb = l.boxId?.let { projection.boxes[it] }
                    if (pb == null || !pb.onShelf) issues += Issue("BOX_NOT_ON_SHELF", "boxId", l.lineId, mapOf("code" to l.boxCode))
                    else if (pb.box.locationId != l.sourceLocationId) issues += Issue("SOURCE_CHANGED", "boxId", l.lineId, mapOf("code" to l.boxCode))
                    l.boxId?.let { projection.lockedBy[it] }?.let { other -> issues += Issue("BOX_IN_OTHER_PENDING", "boxId", l.lineId, mapOf("code" to l.boxCode, "receipt" to other)) }
                    if (type == ReceiptType.TRANSFER) {
                        if (l.destLocationId == null) issues += Issue("LOCATION_REQUIRED", "destinationLocationId")
                        else {
                            if (l.destLocationId == l.sourceLocationId) issues += Issue("SAME_LOCATION", "destinationLocationId", l.lineId)
                            slots[l.destLocationId] = (slots[l.destLocationId] ?: 0) + 1
                            l.sourceLocationId?.let { slots[it] = (slots[it] ?: 0) - 1 }
                        }
                    }
                }
                ReceiptType.RETURN -> {
                    if (l.originalIssueLineId == null) issues += Issue("ORIGINAL_ISSUE_REQUIRED", "originalIssueLineId", l.lineId)
                    // Thùng mới có quy cách riêng (chọn ở form): số PCS hoàn không được vượt quy cách đó.
                    if (l.containerKind == ContainerKind.NEW.name && l.actualPcs > l.packSize) issues += Issue("CONTAINER_OVERFLOW", "actualPcs", l.lineId)
                    if (l.containerKind != ContainerKind.EXISTING.name) l.destLocationId?.let { slots[it] = (slots[it] ?: 0) + 1 }
                }
            }
        }
        for ((locId, need) in slots) {
            if (need <= 0) continue
            val loc = locations[locId] ?: continue
            if (!loc.active) issues += Issue("LOCATION_INACTIVE", "destinationLocationId", params = mapOf("location" to loc.code))
            val free = projection.free(loc)
            if (need > free) issues += Issue("LOCATION_FULL", "destinationLocationId", params = mapOf("location" to loc.code, "free" to "$free", "need" to "$need"))
        }
        return issues
    }

    /** Một transaction: phiếu PENDING_SYNC + dòng đông cứng + outbox (payload bất biến) + sự kiện cục bộ. */
    suspend fun complete(localId: String, projection: Projection, locations: Map<String, LocationEntity>): CompleteResult {
        val r = db.receipts().receiptNow(localId) ?: return CompleteResult.Invalid(listOf(Issue("NOT_FOUND")))
        if (r.businessStatus != BusinessStatus.DRAFT.name) return CompleteResult.Invalid(listOf(Issue("NOT_DRAFT")))
        val lines = db.receipts().linesNow(localId)
        val wh = session.active?.warehouse
        val today = BusinessCalendar.today(wh?.timeZone)
        val issues = validate(r, lines, projection, locations, today)
        if (issues.isNotEmpty()) return CompleteResult.Invalid(issues)
        val operationId = UUID.randomUUID().toString()
        val request = buildPayload(r, lines, operationId)
        val payload = ApiJson.encodeToString(ReceiptOperationRequest.serializer(), request)
        val hash = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it) }
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.outbox().upsert(OutboxEntity(
                operationId = operationId, receiptLocalId = localId, accountId = r.ownerAccountId, warehouseId = r.warehouseId, payloadJson = payload,
                payloadHash = hash, schemaVersion = 1, transportState = TransportState.NONE.name, selectedForSync = false, autoSendWhenOnline = false,
                attemptCount = 0, lastAttemptAt = null, lastError = null, dependsOn = request.dependsOnOperationIds.joinToString(","), createdAt = now,
                finalResult = null,
            ))
            db.receipts().upsert(r.copy(businessStatus = BusinessStatus.PENDING_SYNC.name, transportState = TransportState.NONE.name,
                operationId = operationId, savedAt = now, totalPcs = lines.sumOf { it.actualPcs }, lineCount = lines.size, updatedAt = now))
            event(localId, LocalEvents.SAVED_ON_DEVICE)
        }
        return CompleteResult.Saved(localId)
    }

    fun buildPayload(r: ReceiptEntity, lines: List<ReceiptLineEntity>, operationId: String): ReceiptOperationRequest {
        val type = ReceiptType.fromWire(r.type)
        val reqLines = lines.sortedBy { it.lineNo }.map { l ->
            when (type) {
                ReceiptType.INBOUND -> ReceiptLineRequest(
                    lineId = l.lineId, groupId = l.groupId, productId = l.productId, boxId = l.boxId, boxCode = l.boxCode,
                    batch = BatchRequest(l.batchId ?: "", l.receivedDate ?: r.businessDate, l.externalBatchCode), shelvedDate = l.shelvedDate,
                    destinationLocationId = l.destLocationId, packSize = l.packSize, actualPcs = l.actualPcs, note = l.note,
                )
                ReceiptType.ISSUE, ReceiptType.TRANSFER -> ReceiptLineRequest(
                    lineId = l.lineId, productId = l.productId, boxId = l.boxId, boxCode = l.boxCode, sourceLocationId = l.sourceLocationId,
                    destinationLocationId = if (type == ReceiptType.TRANSFER) l.destLocationId else null, packSize = l.packSize,
                    actualPcs = l.actualPcs, precondition = LinePrecondition(l.boxVersion, l.afterOperationId), note = l.note,
                )
                ReceiptType.RETURN -> ReceiptLineRequest(
                    lineId = l.lineId, productId = l.productId, boxId = l.sourceBoxId, boxCode = l.boxCode, destinationLocationId = l.destLocationId,
                    packSize = l.packSize, actualPcs = l.actualPcs, originalIssueLineId = l.originalIssueLineId, returnMode = l.returnMode,
                    container = ReturnContainerRequest(l.containerKind ?: ContainerKind.ORIGINAL.name, l.containerBoxId, l.newBoxCode), note = l.note,
                )
            }
        }
        return ReceiptOperationRequest(
            operationId = operationId, warehouseId = r.warehouseId, clientReceiptId = r.clientReceiptId, localDisplayNumber = r.localNumber,
            type = r.type, businessDate = r.businessDate, clientCreatedAt = Instant.ofEpochMilli(r.createdAt).toString(), reason = r.reason.trim(),
            note = r.note?.trim()?.takeIf { it.isNotEmpty() }, departmentId = r.departmentId, eligibilityConfirmed = r.eligibilityConfirmed,
            replacesOperationId = r.replacesOperationId, dependsOnOperationIds = lines.mapNotNull { it.afterOperationId }.distinct(), lines = reqLines,
        )
    }

    /** Chỉ phiếu CHƯA TỪNG GỬI mới chuyển về nháp; operation cũ bị thu hồi có ghi vết. */
    suspend fun revertToDraft(localId: String): Boolean = db.withTransaction {
        val r = db.receipts().receiptNow(localId) ?: return@withTransaction false
        if (r.businessStatus != BusinessStatus.PENDING_SYNC.name) return@withTransaction false
        val o = r.operationId?.let { db.outbox().get(it) }
        if (o != null && (o.attemptCount > 0 || o.transportState !in listOf(TransportState.NONE.name, TransportState.READY.name))) return@withTransaction false
        o?.let { db.outbox().delete(it.operationId) }
        db.receipts().upsert(r.copy(businessStatus = BusinessStatus.DRAFT.name, transportState = TransportState.NONE.name, operationId = null,
            savedAt = null, updatedAt = System.currentTimeMillis()))
        event(localId, LocalEvents.REVERTED_TO_DRAFT, o?.operationId)
        true
    }

    /** Bản thay thế: nháp mới liên kết phiếu bị từ chối/hủy; operationId mới khi hoàn tất. */
    suspend fun createReplacement(localId: String): String? = db.withTransaction {
        val r = db.receipts().receiptNow(localId) ?: return@withTransaction null
        if (r.businessStatus != BusinessStatus.NEEDS_ACTION.name || r.source != "LOCAL" || r.replacedByLocalId != null) return@withTransaction null
        val lines = db.receipts().linesNow(localId)
        val type = ReceiptType.fromWire(r.type)
        val newId = createDraft(type)
        val draft = db.receipts().receiptNow(newId)!!
        db.receipts().upsert(draft.copy(departmentId = r.departmentId, reason = r.reason, note = r.note, eligibilityConfirmed = false,
            replacesOperationId = r.operationId, replacesLocalId = r.localId))
        val groupIds = HashMap<String, String>()
        db.receipts().groupsNow(localId).forEach { g ->
            val ng = UUID.randomUUID().toString()
            groupIds[g.groupId] = ng
            db.receipts().upsertGroup(g.copy(groupId = ng, receiptLocalId = newId))
        }
        db.receipts().upsertLines(lines.map {
            it.copy(lineId = UUID.randomUUID().toString(), receiptLocalId = newId, groupId = it.groupId?.let { g -> groupIds[g] ?: g },
                boxId = if (type == ReceiptType.INBOUND) UUID.randomUUID().toString() else it.boxId,
                containerBoxId = if (it.containerKind == ContainerKind.NEW.name) UUID.randomUUID().toString() else it.containerBoxId,
                errorCode = null, errorMessage = null)
        })
        refreshTotals(newId)
        db.receipts().upsert(r.copy(replacedByLocalId = newId, updatedAt = System.currentTimeMillis()))
        event(localId, LocalEvents.REPLACEMENT_CREATED, newId)
        newId
    }

    suspend fun unsyncedCount(aid: String): Int =
        db.receipts().receipts(aid, session.active?.warehouse?.warehouseId ?: "").first()
            .count { it.source == "LOCAL" && (it.businessStatus == BusinessStatus.DRAFT.name || it.businessStatus == BusinessStatus.PENDING_SYNC.name) }

    suspend fun event(localId: String, type: String, detail: String? = null) {
        val r = db.receipts().receiptNow(localId) ?: return
        db.events().insert(LocalEventEntity(UUID.randomUUID().toString(), r.ownerAccountId, r.warehouseId, localId, type, System.currentTimeMillis(), detail))
    }
}
