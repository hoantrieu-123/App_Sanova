package com.sanova.wms.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// ---------------------------------------------------------------- tài khoản (không chứa mật khẩu/token)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val username: String,
    val displayName: String,
    val employeeCode: String,
    val lastLoginAt: Long,
)

@Entity(tableName = "account_warehouses", primaryKeys = ["accountId", "warehouseId"])
data class AccountWarehouseEntity(
    val accountId: String,
    val warehouseId: String,
    val code: String,
    val name: String,
    val role: String,
    val timeZone: String,
    val ledgerStartDate: String?,
)

// ---------------------------------------------------------------- cache ĐÃ XÁC NHẬN từ máy chủ (theo kho)

@Entity(tableName = "products")
data class ProductEntity(
    @PrimaryKey val id: String,
    val canonicalCode: String,
    val name: String,
    val boxPrefix: String,
    val shortCode: String,
    val defaultPackSize: Int,
    val active: Boolean,
    val sortOrder: Int,
    /** "CONTEXT:ALIAS" nối bằng dấu phẩy. */
    val aliases: String,
)

@Entity(tableName = "departments", indices = [Index("warehouseId")])
data class DepartmentEntity(
    @PrimaryKey val id: String,
    val warehouseId: String,
    val code: String,
    val name: String,
    val kind: String,
    val active: Boolean,
)

@Entity(tableName = "shelves", indices = [Index("warehouseId")])
data class ShelfEntity(
    @PrimaryKey val id: String,
    val warehouseId: String,
    val code: String,
    val name: String,
    val active: Boolean,
    val version: Int,
)

@Entity(tableName = "locations", indices = [Index("warehouseId"), Index("shelfId")])
data class LocationEntity(
    @PrimaryKey val id: String,
    val warehouseId: String,
    val shelfId: String,
    val shelfCode: String,
    val tierCode: String,
    val tierName: String,
    val code: String,
    val capacitySlots: Int,
    val occupiedSlots: Int,
    val active: Boolean,
    val version: Int,
    val sortOrder: Int,
    /** ID sản phẩm được phép, nối bằng dấu phẩy; rỗng = mọi sản phẩm. */
    val allowedProductIds: String,
)

@Entity(tableName = "boxes", indices = [Index("warehouseId"), Index(value = ["warehouseId", "boxCode"])])
data class BoxEntity(
    @PrimaryKey val id: String,
    val warehouseId: String,
    val boxCode: String,
    val productId: String,
    val productCode: String,
    val batchId: String,
    val receivedDate: String,
    val externalBatchCode: String?,
    val shelvedDate: String?,
    val packSize: Int,
    val state: String,
    val locationId: String?,
    val onShelfPcs: Int,
    val version: Int,
    val lastOperationId: String?,
    val sourceBoxId: String?,
    val updatedAt: Long,
)

@Entity(tableName = "issue_lines", indices = [Index("warehouseId"), Index("boxId")])
data class IssueLineEntity(
    @PrimaryKey val issueLineId: String,
    val warehouseId: String,
    val receiptId: String,
    val receiptNumber: String,
    val issueDate: String,
    val boxId: String,
    val boxCode: String,
    val productId: String,
    val departmentId: String?,
    val packSize: Int,
    val issuedPcs: Int,
    val returnedPcs: Int,
)

@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey val warehouseId: String,
    val cursor: Long,
    val lastSuccessAt: Long?,
    val lastAttemptAt: Long?,
    val lastError: String?,
)

// ---------------------------------------------------------------- phiếu: nháp/chờ trên máy + bản sao phiếu máy chủ

/**
 * ownerAccountId là phân vùng người xem: phiếu cục bộ thuộc người lập; phiếu tải từ máy chủ thuộc tài khoản đã tải.
 * Tài khoản khác đăng nhập trên cùng máy không thấy các dòng này.
 */
@Entity(
    tableName = "receipts",
    indices = [Index(value = ["ownerAccountId", "warehouseId"]), Index(value = ["ownerAccountId", "clientReceiptId"], unique = true)],
)
data class ReceiptEntity(
    @PrimaryKey val localId: String,
    val ownerAccountId: String,
    val warehouseId: String,
    val clientReceiptId: String,
    /** LOCAL: lập trên máy này. SERVER: tải từ máy chủ. */
    val source: String,
    val type: String,
    val businessStatus: String,
    val transportState: String,
    val localNumber: String,
    val serverNumber: String?,
    val serverReceiptId: String?,
    val creatorId: String,
    val creatorName: String,
    val businessDate: String,
    val createdAt: Long,
    val savedAt: Long?,
    val sentAt: Long?,
    val committedAt: Long?,
    val serverReceivedAt: Long?,
    val departmentId: String?,
    val reason: String,
    val note: String?,
    val eligibilityConfirmed: Boolean,
    val totalPcs: Int,
    val lineCount: Int,
    val operationId: String?,
    val replacesOperationId: String?,
    val replacesLocalId: String?,
    val replacedByLocalId: String?,
    val errorsJson: String?,
    val lastTransportError: String?,
    /** Đã đồng bộ nhưng chưa tải được tồn mới. */
    val cacheRefreshFailed: Boolean,
    val updatedAt: Long,
)

@Entity(tableName = "receipt_lines", indices = [Index("receiptLocalId")])
data class ReceiptLineEntity(
    @PrimaryKey val lineId: String,
    val receiptLocalId: String,
    val groupId: String?,
    val lineNo: Int,
    val productId: String,
    val productCode: String,
    val boxId: String?,
    val boxCode: String,
    val batchId: String?,
    val receivedDate: String?,
    val externalBatchCode: String?,
    val shelvedDate: String?,
    val sourceLocationId: String?,
    val sourceLocationCode: String?,
    val destLocationId: String?,
    val destLocationCode: String?,
    val packSize: Int,
    val actualPcs: Int,
    val returnMode: String?,
    val originalIssueLineId: String?,
    val sourceBoxId: String?,
    val containerKind: String?,
    val containerBoxId: String?,
    val newBoxCode: String?,
    val boxVersion: Int?,
    val afterOperationId: String?,
    val note: String?,
    val errorCode: String?,
    val errorMessage: String?,
)

/** Nhóm nhập (thuộc tính chung của một dải mã) lưu bền vững để sửa/sinh lại không nhân đôi. */
@Entity(tableName = "inbound_groups", indices = [Index("receiptLocalId")])
data class InboundGroupEntity(
    @PrimaryKey val groupId: String,
    val receiptLocalId: String,
    val productId: String?,
    val receivedDate: String?,
    val shelvedDate: String?,
    val externalBatchCode: String?,
    val batchId: String,
    val packSize: Int?,
    val shelfId: String?,
    val locationId: String?,
    val firstBoxCode: String,
    val boxCount: Int?,
    val generated: Boolean,
    val sortOrder: Int,
)

/** Hàng đợi gửi bền vững. Payload bất biến sau lần gửi đầu tiên. */
@Entity(tableName = "outbox", indices = [Index(value = ["accountId", "warehouseId"]), Index("receiptLocalId")])
data class OutboxEntity(
    @PrimaryKey val operationId: String,
    val receiptLocalId: String,
    val accountId: String,
    val warehouseId: String,
    val payloadJson: String,
    val payloadHash: String,
    val schemaVersion: Int,
    val transportState: String,
    val selectedForSync: Boolean,
    val autoSendWhenOnline: Boolean,
    val attemptCount: Int,
    val lastAttemptAt: Long?,
    val lastError: String?,
    /** operationId cha, nối bằng dấu phẩy. */
    val dependsOn: String,
    val createdAt: Long,
    /** COMMITTED / REJECTED khi đã có kết quả cuối cùng; null = chưa kết luận. */
    val finalResult: String?,
)

/** Nhật ký cục bộ của phiếu ("Đã lưu trên máy", "Đã gửi", "Chờ xác minh"...). Chỉ có trên thiết bị này. */
@Entity(tableName = "local_events", indices = [Index("receiptLocalId"), Index(value = ["accountId", "warehouseId"])])
data class LocalEventEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val warehouseId: String,
    val receiptLocalId: String,
    val type: String,
    val at: Long,
    val detail: String?,
)

// ---------------------------------------------------------------- thông báo (sự kiện máy chủ theo người xem)

@Entity(tableName = "notifications", primaryKeys = ["viewerAccountId", "eventId"], indices = [Index(value = ["viewerAccountId", "warehouseId"])])
data class NotificationEntity(
    val viewerAccountId: String,
    val eventId: String,
    val warehouseId: String,
    val receiptId: String,
    val operationId: String,
    val eventType: String,
    val statusVersion: Int,
    val receiptType: String,
    val receiptNumber: String,
    val creatorId: String,
    val creatorName: String,
    val summaryCode: String,
    val summary: String,
    val totalPcs: Int,
    val serverAt: Long,
    val clientReportedAt: Long?,
    val readAt: Long?,
    val changeSeq: Long,
)

/** Thao tác đọc thông báo khi offline: hàng đợi nhẹ riêng, không tính là phiếu kho. */
@Entity(tableName = "pending_reads")
data class PendingReadEntity(
    @PrimaryKey val eventId: String,
    val viewerAccountId: String,
    val at: Long,
)

// ---------------------------------------------------------------- tiến trình đồng bộ

@Entity(tableName = "sync_batches", indices = [Index(value = ["accountId", "warehouseId"])])
data class SyncBatchEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val warehouseId: String,
    val startedAt: Long,
    val finishedAt: Long?,
    val total: Int,
    val committed: Int,
    val needsAction: Int,
    val unknown: Int,
    val waiting: Int,
    val state: String,
)

@Entity(tableName = "sync_batch_items", primaryKeys = ["batchId", "receiptLocalId"])
data class SyncBatchItemEntity(
    val batchId: String,
    val receiptLocalId: String,
    val position: Int,
    val result: String?,
    val message: String?,
)

/** Cache chỉ đọc (báo cáo, đối soát, chi tiết box) kèm thời điểm tải. */
@Entity(tableName = "kv_cache")
data class KvCacheEntity(
    @PrimaryKey val key: String,
    val json: String,
    val savedAt: Long,
)
