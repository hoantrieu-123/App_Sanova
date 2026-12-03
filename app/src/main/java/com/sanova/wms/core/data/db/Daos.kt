package com.sanova.wms.core.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Upsert suspend fun upsertAccount(a: AccountEntity)
    @Query("SELECT * FROM accounts WHERE id = :id") suspend fun account(id: String): AccountEntity?
    @Query("DELETE FROM account_warehouses WHERE accountId = :accountId") suspend fun clearWarehouses(accountId: String)
    @Upsert suspend fun upsertWarehouses(list: List<AccountWarehouseEntity>)
    @Query("SELECT * FROM account_warehouses WHERE accountId = :accountId ORDER BY code") suspend fun warehouses(accountId: String): List<AccountWarehouseEntity>
}

@Dao
interface CatalogDao {
    @Query("SELECT * FROM products ORDER BY sortOrder") fun products(): Flow<List<ProductEntity>>
    @Query("SELECT * FROM products ORDER BY sortOrder") suspend fun productsNow(): List<ProductEntity>
    @Upsert suspend fun upsertProducts(list: List<ProductEntity>)
    /** Danh mục máy chủ luôn gửi đầy đủ: sản phẩm không còn trong danh sách là sản phẩm quản trị đã xóa (chỉ xóa được khi chưa dùng). */
    @Query("DELETE FROM products WHERE id NOT IN (:ids)") suspend fun deleteProductsNotIn(ids: List<String>)

    @Query("SELECT * FROM departments WHERE warehouseId = :wid AND active = 1 ORDER BY code") fun departments(wid: String): Flow<List<DepartmentEntity>>
    @Query("DELETE FROM departments WHERE warehouseId = :wid") suspend fun clearDepartments(wid: String)
    @Upsert suspend fun upsertDepartments(list: List<DepartmentEntity>)

    @Query("SELECT * FROM shelves WHERE warehouseId = :wid ORDER BY code") fun shelves(wid: String): Flow<List<ShelfEntity>>
    @Upsert suspend fun upsertShelves(list: List<ShelfEntity>)
    @Query("DELETE FROM shelves WHERE id IN (:ids)") suspend fun deleteShelves(ids: List<String>)

    @Query("SELECT * FROM locations WHERE warehouseId = :wid ORDER BY shelfCode, sortOrder, tierCode") fun locations(wid: String): Flow<List<LocationEntity>>
    @Query("SELECT * FROM locations WHERE warehouseId = :wid ORDER BY shelfCode, sortOrder, tierCode") suspend fun locationsNow(wid: String): List<LocationEntity>
    @Upsert suspend fun upsertLocations(list: List<LocationEntity>)
    @Query("DELETE FROM locations WHERE id IN (:ids)") suspend fun deleteLocations(ids: List<String>)

    @Query("SELECT * FROM boxes WHERE warehouseId = :wid") fun boxes(wid: String): Flow<List<BoxEntity>>
    @Query("SELECT * FROM boxes WHERE warehouseId = :wid") suspend fun boxesNow(wid: String): List<BoxEntity>
    @Query("SELECT * FROM boxes WHERE id = :id") suspend fun box(id: String): BoxEntity?
    @Query("SELECT * FROM boxes WHERE warehouseId = :wid AND boxCode = :code LIMIT 1") suspend fun boxByCode(wid: String, code: String): BoxEntity?
    @Upsert suspend fun upsertBoxes(list: List<BoxEntity>)
    @Query("DELETE FROM boxes WHERE id IN (:ids)") suspend fun deleteBoxes(ids: List<String>)

    @Query("SELECT * FROM issue_lines WHERE warehouseId = :wid") fun issueLines(wid: String): Flow<List<IssueLineEntity>>
    @Query("SELECT * FROM issue_lines WHERE boxId = :boxId ORDER BY issueDate DESC") suspend fun issueLinesForBox(boxId: String): List<IssueLineEntity>
    @Upsert suspend fun upsertIssueLines(list: List<IssueLineEntity>)
    @Query("DELETE FROM issue_lines WHERE receiptId IN (:receiptIds)") suspend fun deleteIssueLinesOfReceipts(receiptIds: List<String>)

    @Query("SELECT * FROM sync_cursors WHERE warehouseId = :wid") suspend fun cursor(wid: String): SyncCursorEntity?
    @Query("SELECT * FROM sync_cursors WHERE warehouseId = :wid") fun cursorFlow(wid: String): Flow<SyncCursorEntity?>
    @Upsert suspend fun upsertCursor(c: SyncCursorEntity)

    @Query("DELETE FROM boxes WHERE warehouseId = :wid") suspend fun clearBoxes(wid: String)
    @Query("DELETE FROM issue_lines WHERE warehouseId = :wid") suspend fun clearIssueLines(wid: String)
    @Query("DELETE FROM locations WHERE warehouseId = :wid") suspend fun clearLocations(wid: String)
    @Query("DELETE FROM shelves WHERE warehouseId = :wid") suspend fun clearShelves(wid: String)
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts WHERE ownerAccountId = :owner AND warehouseId = :wid ORDER BY COALESCE(serverReceivedAt, savedAt, createdAt) DESC")
    fun receipts(owner: String, wid: String): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE ownerAccountId = :owner AND warehouseId = :wid AND source = 'LOCAL' AND businessStatus = 'PENDING_SYNC' ORDER BY savedAt")
    fun pending(owner: String, wid: String): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE ownerAccountId = :owner AND warehouseId = :wid AND source = 'LOCAL' AND businessStatus = 'PENDING_SYNC' ORDER BY savedAt")
    suspend fun pendingNow(owner: String, wid: String): List<ReceiptEntity>

    @Query("SELECT * FROM receipts WHERE localId = :localId") fun receipt(localId: String): Flow<ReceiptEntity?>
    @Query("SELECT * FROM receipts WHERE localId = :localId") suspend fun receiptNow(localId: String): ReceiptEntity?
    @Query("SELECT * FROM receipts WHERE ownerAccountId = :owner AND clientReceiptId = :clientReceiptId") suspend fun byClientId(owner: String, clientReceiptId: String): ReceiptEntity?
    @Query("SELECT * FROM receipts WHERE operationId = :operationId") suspend fun byOperation(operationId: String): ReceiptEntity?
    @Query("SELECT * FROM receipts WHERE ownerAccountId = :owner AND serverReceiptId = :serverId LIMIT 1") suspend fun byServerId(owner: String, serverId: String): ReceiptEntity?
    @Upsert suspend fun upsert(r: ReceiptEntity)
    @Query("DELETE FROM receipts WHERE localId = :localId") suspend fun delete(localId: String)
    @Query("SELECT localId FROM receipts WHERE serverReceiptId IN (:ids)") suspend fun localIdsByServerIds(ids: List<String>): List<String>

    @Query("SELECT * FROM receipt_lines WHERE receiptLocalId = :localId ORDER BY lineNo") fun lines(localId: String): Flow<List<ReceiptLineEntity>>
    @Query("SELECT * FROM receipt_lines WHERE receiptLocalId = :localId ORDER BY lineNo") suspend fun linesNow(localId: String): List<ReceiptLineEntity>
    @Query("SELECT * FROM receipt_lines WHERE receiptLocalId IN (:ids)") suspend fun linesFor(ids: List<String>): List<ReceiptLineEntity>
    @Upsert suspend fun upsertLines(lines: List<ReceiptLineEntity>)
    @Query("DELETE FROM receipt_lines WHERE receiptLocalId = :localId") suspend fun deleteLines(localId: String)
    @Query("DELETE FROM receipt_lines WHERE lineId IN (:ids)") suspend fun deleteLinesById(ids: List<String>)
    @Query("DELETE FROM receipt_lines WHERE receiptLocalId = :localId AND groupId = :groupId") suspend fun deleteGroupLines(localId: String, groupId: String)

    @Query("SELECT * FROM inbound_groups WHERE receiptLocalId = :localId ORDER BY sortOrder") fun groups(localId: String): Flow<List<InboundGroupEntity>>
    @Query("SELECT * FROM inbound_groups WHERE receiptLocalId = :localId ORDER BY sortOrder") suspend fun groupsNow(localId: String): List<InboundGroupEntity>
    @Query("SELECT * FROM inbound_groups WHERE groupId = :groupId") suspend fun group(groupId: String): InboundGroupEntity?
    @Upsert suspend fun upsertGroup(g: InboundGroupEntity)
    @Query("DELETE FROM inbound_groups WHERE groupId = :groupId") suspend fun deleteGroup(groupId: String)
    @Query("DELETE FROM inbound_groups WHERE receiptLocalId = :localId") suspend fun deleteGroups(localId: String)
}

@Dao
interface OutboxDao {
    @Upsert suspend fun upsert(o: OutboxEntity)
    @Query("SELECT * FROM outbox WHERE operationId = :id") suspend fun get(id: String): OutboxEntity?
    @Query("SELECT * FROM outbox WHERE receiptLocalId = :localId AND finalResult IS NULL LIMIT 1") suspend fun openForReceipt(localId: String): OutboxEntity?
    @Query("SELECT * FROM outbox WHERE receiptLocalId = :localId ORDER BY createdAt DESC LIMIT 1") suspend fun latestForReceipt(localId: String): OutboxEntity?
    @Query("SELECT * FROM outbox WHERE accountId = :aid AND warehouseId = :wid AND finalResult IS NULL ORDER BY createdAt") suspend fun open(aid: String, wid: String): List<OutboxEntity>
    @Query("SELECT * FROM outbox WHERE accountId = :aid AND warehouseId = :wid AND finalResult IS NULL ORDER BY createdAt") fun openFlow(aid: String, wid: String): Flow<List<OutboxEntity>>
    @Query("SELECT * FROM outbox WHERE transportState = 'SENDING'") suspend fun sending(): List<OutboxEntity>
    @Query("DELETE FROM outbox WHERE operationId = :id") suspend fun delete(id: String)
    @Query("DELETE FROM outbox WHERE receiptLocalId IN (:localIds)") suspend fun deleteForReceipts(localIds: List<String>)
}

@Dao
interface EventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(e: LocalEventEntity)
    @Query("SELECT * FROM local_events WHERE receiptLocalId = :localId ORDER BY at DESC") fun forReceipt(localId: String): Flow<List<LocalEventEntity>>
    @Query("SELECT * FROM local_events WHERE accountId = :aid AND warehouseId = :wid ORDER BY at DESC LIMIT 300") fun recent(aid: String, wid: String): Flow<List<LocalEventEntity>>
    @Query("DELETE FROM local_events WHERE receiptLocalId IN (:localIds)") suspend fun deleteForReceipts(localIds: List<String>)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE viewerAccountId = :viewer AND warehouseId = :wid ORDER BY serverAt DESC, statusVersion DESC")
    fun observe(viewer: String, wid: String): Flow<List<NotificationEntity>>
    @Query("SELECT * FROM notifications WHERE viewerAccountId = :viewer AND receiptId = :receiptId ORDER BY statusVersion")
    fun forReceipt(viewer: String, receiptId: String): Flow<List<NotificationEntity>>
    @Upsert suspend fun upsert(list: List<NotificationEntity>)
    @Query("DELETE FROM notifications WHERE receiptId IN (:receiptIds)") suspend fun deleteForReceipts(receiptIds: List<String>)
    @Query("UPDATE notifications SET readAt = :at WHERE viewerAccountId = :viewer AND eventId IN (:ids) AND readAt IS NULL")
    suspend fun markRead(viewer: String, ids: List<String>, at: Long)
    @Query("UPDATE notifications SET readAt = :at WHERE viewerAccountId = :viewer AND warehouseId = :wid AND changeSeq <= :upTo AND readAt IS NULL")
    suspend fun markAllRead(viewer: String, wid: String, upTo: Long, at: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun queueRead(list: List<PendingReadEntity>)
    @Query("SELECT * FROM pending_reads WHERE viewerAccountId = :viewer") suspend fun pendingReads(viewer: String): List<PendingReadEntity>
    @Query("DELETE FROM pending_reads WHERE eventId IN (:ids)") suspend fun clearPendingReads(ids: List<String>)
}

@Dao
interface SyncBatchDao {
    @Upsert suspend fun upsert(b: SyncBatchEntity)
    @Upsert suspend fun upsertItems(items: List<SyncBatchItemEntity>)
    @Query("SELECT * FROM sync_batches WHERE id = :id") fun batch(id: String): Flow<SyncBatchEntity?>
    @Query("SELECT * FROM sync_batches WHERE id = :id") suspend fun batchNow(id: String): SyncBatchEntity?
    @Query("SELECT * FROM sync_batch_items WHERE batchId = :id ORDER BY position") fun items(id: String): Flow<List<SyncBatchItemEntity>>
    @Query("SELECT * FROM sync_batch_items WHERE batchId = :id ORDER BY position") suspend fun itemsNow(id: String): List<SyncBatchItemEntity>
    @Query("SELECT * FROM sync_batches WHERE accountId = :aid AND warehouseId = :wid ORDER BY startedAt DESC LIMIT 1") fun latest(aid: String, wid: String): Flow<SyncBatchEntity?>
}

@Dao
interface KvDao {
    @Upsert suspend fun put(e: KvCacheEntity)
    @Query("SELECT * FROM kv_cache WHERE `key` = :key") suspend fun get(key: String): KvCacheEntity?
}

@Database(
    entities = [
        AccountEntity::class, AccountWarehouseEntity::class, ProductEntity::class, DepartmentEntity::class, ShelfEntity::class,
        LocationEntity::class, BoxEntity::class, IssueLineEntity::class, SyncCursorEntity::class, ReceiptEntity::class,
        ReceiptLineEntity::class, InboundGroupEntity::class, OutboxEntity::class, LocalEventEntity::class, NotificationEntity::class,
        PendingReadEntity::class, SyncBatchEntity::class, SyncBatchItemEntity::class, KvCacheEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class SanovaDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun catalog(): CatalogDao
    abstract fun receipts(): ReceiptDao
    abstract fun outbox(): OutboxDao
    abstract fun events(): EventDao
    abstract fun notifications(): NotificationDao
    abstract fun syncBatches(): SyncBatchDao
    abstract fun kv(): KvDao
}
