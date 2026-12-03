package com.sanova.wms.core.data.net

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

// ---------------------------------------------------------------- auth

@Serializable data class LoginRequest(val username: String, val password: String, val deviceId: String, val deviceName: String?)
@Serializable data class RefreshRequest(val refreshToken: String, val deviceId: String)
@Serializable data class UserDto(val id: String, val username: String, val employeeCode: String, val displayName: String)
@Serializable data class WarehouseAccessDto(
    val id: String, val code: String, val name: String, val role: String, val businessTimeZone: String, val ledgerStartDate: String? = null,
)
@Serializable data class SessionResponse(
    val accessToken: String,
    val accessTokenExpiresAt: String,
    val refreshToken: String,
    val refreshTokenExpiresAt: String,
    val sessionId: String,
    val offlineGrantExpiresAt: String,
    val user: UserDto,
    val warehouses: List<WarehouseAccessDto>,
    val serverTime: String,
)
@Serializable data class MeResponse(val user: UserDto, val warehouses: List<WarehouseAccessDto>, val offlineGrantExpiresAt: String, val serverTime: String)
@Serializable data class ProblemBody(
    val status: Int = 0, val code: String = "", val message: String = "", val correlationId: String = "", val details: JsonElement? = null,
)

// ---------------------------------------------------------------- catalog / change feed

@Serializable data class ProductDto(
    val id: String, val canonicalCode: String, val name: String, val boxPrefix: String, val shortCode: String, val defaultPackSize: Int,
    val active: Boolean, val sortOrder: Int, val aliases: List<String> = emptyList(),
)
@Serializable data class DepartmentDto(val id: String, val code: String, val name: String, val kind: String, val active: Boolean)
@Serializable data class ShelfDto(val id: String, val code: String, val name: String, val active: Boolean, val version: Int, val changeSeq: Long = 0)
@Serializable data class LocationDto(
    val id: String, val shelfId: String, val shelfCode: String, val tierCode: String, val tierName: String, val code: String,
    val capacitySlots: Int, val occupiedSlots: Int, val active: Boolean, val version: Int, val sortOrder: Int,
    val allowedProductIds: List<String> = emptyList(), val changeSeq: Long = 0,
)
@Serializable data class BoxDto(
    val id: String, val boxCode: String, val productId: String, val productCode: String, val batchId: String, val receivedDate: String,
    val externalBatchCode: String? = null, val expiryDate: String? = null, val shelvedDate: String? = null, val packSize: Int, val state: String,
    val locationId: String? = null, val onShelfPcs: Int, val version: Int, val lastOperationId: String? = null, val sourceBoxId: String? = null,
    val updatedAt: String, val changeSeq: Long = 0,
)
@Serializable data class IssueLineDto(
    val issueLineId: String, val receiptId: String, val receiptNumber: String, val issueDate: String, val boxId: String, val boxCode: String,
    val productId: String, val departmentId: String? = null, val packSize: Int, val issuedPcs: Int, val returnedPcs: Int, val remainingPcs: Int,
    val changeSeq: Long = 0,
)
@Serializable data class OperationError(
    val code: String, val message: String, val lineId: String? = null, val field: String? = null, val params: Map<String, String>? = null,
)
@Serializable data class ReceiptLineDto(
    val id: String, val clientLineId: String, val groupId: String? = null, val lineNo: Int, val productId: String, val productCode: String,
    val boxId: String? = null, val boxCode: String, val batchId: String? = null, val receivedDate: String? = null, val shelvedDate: String? = null,
    val sourceLocationId: String? = null, val sourceLocationCode: String? = null, val destinationLocationId: String? = null,
    val destinationLocationCode: String? = null, val packSize: Int, val actualPcs: Int, val returnMode: String? = null,
    val originalIssueLineId: String? = null, val sourceBoxId: String? = null, val containerKind: String? = null, val note: String? = null,
)
@Serializable data class ReceiptDto(
    val id: String, val operationId: String, val clientReceiptId: String, val localDisplayNumber: String, val serverDisplayNumber: String? = null,
    val warehouseId: String, val type: String, val status: String, val creatorId: String, val creatorName: String, val creatorCode: String,
    val businessDate: String, val clientCreatedAt: String, val serverReceivedAt: String, val committedAt: String? = null,
    val departmentId: String? = null, val departmentName: String? = null, val reason: String, val note: String? = null, val totalPcs: Int,
    val lineCount: Int, val replacesOperationId: String? = null, val errors: List<OperationError> = emptyList(), val changeSeq: Long = 0,
    val lines: List<ReceiptLineDto>? = null,
)
@Serializable data class EventDto(
    val id: String, val receiptId: String, val operationId: String, val eventType: String, val statusVersion: Int, val receiptType: String,
    val receiptNumber: String, val creatorId: String, val creatorName: String, val summaryCode: String, val summary: String, val totalPcs: Int,
    val serverAt: String, val clientReportedAt: String? = null, val readAt: String? = null, val changeSeq: Long,
)
@Serializable data class ChangesResponse(
    val warehouseId: String, val since: Long, val cursor: Long, val hasMore: Boolean, val reset: Boolean = false, val serverTime: String,
    val businessDate: String, val products: List<ProductDto>, val departments: List<DepartmentDto>, val shelves: List<ShelfDto>,
    val locations: List<LocationDto>, val boxes: List<BoxDto>, val issueLines: List<IssueLineDto>, val receipts: List<ReceiptDto>,
    val events: List<EventDto>,
    /** Kệ/vị trí đã bị xóa trên máy chủ: gỡ khỏi cache (máy chủ cũ không gửi → danh sách trống). */
    val deletedShelfIds: List<String> = emptyList(), val deletedLocationIds: List<String> = emptyList(),
    /** Box, phiếu quản trị đã xóa (hoàn tác phiếu, xóa phiếu bị từ chối, dọn kho): gỡ khỏi máy. */
    val deletedBoxIds: List<String> = emptyList(), val deletedReceiptIds: List<String> = emptyList(),
)
@Serializable data class Page<T>(val items: List<T>, val nextCursor: String? = null)

// ---------------------------------------------------------------- receipt operations

@Serializable data class BatchRequest(val batchId: String, val receivedDate: String, val externalBatchCode: String? = null, val expiryDate: String? = null)
@Serializable data class LinePrecondition(val boxVersion: Int? = null, val afterOperationId: String? = null)
@Serializable data class ReturnContainerRequest(val kind: String, val boxId: String? = null, val newBoxCode: String? = null)
@Serializable data class ReceiptLineRequest(
    val lineId: String,
    val groupId: String? = null,
    val productId: String,
    val boxId: String? = null,
    val boxCode: String = "",
    val batch: BatchRequest? = null,
    val shelvedDate: String? = null,
    val sourceLocationId: String? = null,
    val destinationLocationId: String? = null,
    val packSize: Int = 0,
    val actualPcs: Int,
    val precondition: LinePrecondition? = null,
    val originalIssueLineId: String? = null,
    val returnMode: String? = null,
    val container: ReturnContainerRequest? = null,
    val note: String? = null,
)
@Serializable data class ReceiptOperationRequest(
    val operationId: String,
    val schemaVersion: Int = 1,
    val warehouseId: String,
    val clientReceiptId: String,
    val localDisplayNumber: String,
    val type: String,
    val businessDate: String,
    val clientCreatedAt: String,
    val reason: String,
    val note: String? = null,
    val departmentId: String? = null,
    val eligibilityConfirmed: Boolean = false,
    val replacesOperationId: String? = null,
    val dependsOnOperationIds: List<String> = emptyList(),
    val lines: List<ReceiptLineRequest>,
)
@Serializable data class AffectedBox(
    val boxId: String, val boxCode: String, val locationId: String? = null, val onShelfPcs: Int, val state: String, val version: Int,
    val lastOperationId: String? = null,
)
@Serializable data class ReceiptOperationResponse(
    val operationId: String, val result: String, val receiptId: String? = null, val localDisplayNumber: String = "",
    val serverDisplayNumber: String? = null, val receiptType: String = "", val businessDate: String? = null, val serverReceivedAt: String,
    val committedAt: String? = null, val changeSeq: Long? = null, val errors: List<OperationError> = emptyList(),
    val affectedBoxes: List<AffectedBox> = emptyList(),
)
@Serializable data class CancelOperationRequest(val warehouseId: String)

// ---------------------------------------------------------------- lookup / returns / TL

@Serializable data class BoxHistoryItem(
    val movementId: Long, val kind: String, val businessDate: String, val committedAt: String, val locationId: String? = null,
    val locationCode: String? = null, val deltaPcs: Int, val receiptId: String? = null, val receiptNumber: String? = null,
    val receiptType: String? = null, val creatorName: String? = null, val restricted: Boolean,
)
@Serializable data class BoxDetailDto(
    val box: BoxDto, val locationCode: String? = null, val sourceBoxCode: String? = null, val history: List<BoxHistoryItem>,
    val issueLines: List<IssueLineDto>,
)
@Serializable data class ReturnableIssueLineDto(
    val line: IssueLineDto, val departmentName: String? = null, val boxState: String, val boxLocationId: String? = null,
    val boxLocationCode: String? = null, val boxOnShelfPcs: Int,
)
@Serializable data class NotificationPage(val items: List<EventDto>, val nextCursor: String? = null, val watermark: Long, val unreadCount: Int)
@Serializable data class MarkReadRequest(val eventIds: List<String>)
@Serializable data class MarkAllReadRequest(val upToSeq: Long)
@Serializable data class CreateShelfRequest(val code: String, val name: String)
@Serializable data class UpdateShelfRequest(val name: String, val active: Boolean, val version: Int)
@Serializable data class CreateLocationRequest(val tierCode: String, val tierName: String, val capacitySlots: Int, val allowedProductIds: List<String>?, val sortOrder: Int? = null)
@Serializable data class UpdateLocationRequest(val tierName: String, val capacitySlots: Int, val active: Boolean, val allowedProductIds: List<String>?, val version: Int)
@Serializable data class LocationLabelDto(val locationId: String, val warehouseCode: String, val shelfCode: String, val tierName: String, val code: String, val qrPayload: String)
@Serializable data class ReportLineDto(
    val productId: String? = null, val productCode: String, val openingPcs: Int? = null, val cutoverOpeningPcs: Int, val inboundPcs: Int,
    val returnPcs: Int, val issuedPcs: Int, val transferredPcs: Int, val closingPcs: Int? = null, val closingBoxes: Int? = null,
    val hasMovements: Boolean,
)
@Serializable data class ShelfStockReportDto(
    val warehouseId: String, val scope: String, val from: String, val to: String, val productId: String? = null, val asOf: String, val cursor: Long,
    val completeness: String, val ledgerStartDate: String? = null, val missingReason: String? = null, val totals: ReportLineDto,
    val products: List<ReportLineDto>, val sourceReceiptCount: Int,
)
@Serializable data class ReconciliationRequest(val from: String, val to: String, val locationId: String? = null, val productId: String? = null, val batchId: String? = null)
@Serializable data class ReconciliationItemDto(
    val id: String, val kind: String, val boxId: String? = null, val boxCode: String? = null, val locationId: String? = null,
    val locationCode: String? = null, val productId: String? = null, val receiptId: String? = null, val receiptNumber: String? = null,
    val referencePcs: Int? = null, val computedPcs: Int? = null, val deltaPcs: Int? = null, val result: String, val detail: String,
    val cause: String? = null, val note: String? = null, val resolution: String? = null,
)
@Serializable data class ReconciliationRunDto(
    val id: String, val warehouseId: String, val from: String, val to: String, val locationId: String? = null, val productId: String? = null,
    val batchId: String? = null, val watermark: Long, val status: String, val version: Int, val createdAt: String, val createdByName: String,
    val savedAt: String? = null, val savedByName: String? = null, val matchedCount: Int, val mismatchCount: Int, val insufficientCount: Int,
    val scopeComplete: Boolean, val items: List<ReconciliationItemDto>,
)
@Serializable data class ReconciliationNote(val itemId: String, val cause: String?, val note: String?, val resolution: String?)
@Serializable data class SaveReconciliationRequest(val version: Int, val items: List<ReconciliationNote>)

interface SanovaApi {
    @POST("api/v1/auth/login") suspend fun login(@Body body: LoginRequest): Response<SessionResponse>
    @POST("api/v1/auth/refresh") suspend fun refresh(@Body body: RefreshRequest): Response<SessionResponse>
    @POST("api/v1/auth/logout") suspend fun logout(): Response<Unit>
    /** App đang mở (PresenceHeartbeat): web quản trị hiện thiết bị Trực tuyến. */
    @POST("api/v1/auth/heartbeat") suspend fun heartbeat(): Response<Unit>
    @GET("api/v1/me") suspend fun me(): Response<MeResponse>

    @GET("api/v1/warehouses/{wid}/changes") suspend fun changes(@Path("wid") wid: String, @Query("since") since: Long): Response<ChangesResponse>

    @POST("api/v1/receipt-operations") suspend fun commit(@Body body: ReceiptOperationRequest): Response<ReceiptOperationResponse>
    @GET("api/v1/receipt-operations/{id}") suspend fun operationResult(@Path("id") id: String): Response<ReceiptOperationResponse>
    @POST("api/v1/receipt-operations/{id}/cancel") suspend fun cancel(@Path("id") id: String, @Body body: CancelOperationRequest): Response<ReceiptOperationResponse>
    @GET("api/v1/receipts/{id}") suspend fun receipt(@Path("id") id: String): Response<ReceiptDto>
    @GET("api/v1/receipts/{id}/events") suspend fun receiptEvents(@Path("id") id: String): Response<List<EventDto>>

    @GET("api/v1/boxes/{id}") suspend fun box(@Path("id") id: String): Response<BoxDetailDto>
    @GET("api/v1/warehouses/{wid}/returnable-issue-lines")
    suspend fun returnable(@Path("wid") wid: String, @Query("boxCode") boxCode: String?, @Query("boxId") boxId: String?): Response<List<ReturnableIssueLineDto>>

    @GET("api/v1/warehouses/{wid}/notifications")
    suspend fun notifications(@Path("wid") wid: String, @Query("cursor") cursor: String?, @Query("limit") limit: Int = 100): Response<NotificationPage>
    @POST("api/v1/notifications/read") suspend fun markRead(@Body body: MarkReadRequest): Response<Unit>
    @POST("api/v1/warehouses/{wid}/notifications/read-all") suspend fun markAllRead(@Path("wid") wid: String, @Body body: MarkAllReadRequest): Response<Unit>

    @POST("api/v1/warehouses/{wid}/shelves") suspend fun createShelf(@Path("wid") wid: String, @Body body: CreateShelfRequest): Response<ShelfDto>
    @PUT("api/v1/shelves/{id}") suspend fun updateShelf(@Path("id") id: String, @Body body: UpdateShelfRequest): Response<ShelfDto>
    @DELETE("api/v1/shelves/{id}") suspend fun deleteShelf(@Path("id") id: String, @Query("version") version: Int): Response<Unit>
    @POST("api/v1/shelves/{id}/locations") suspend fun createLocation(@Path("id") shelfId: String, @Body body: CreateLocationRequest): Response<LocationDto>
    @PUT("api/v1/locations/{id}") suspend fun updateLocation(@Path("id") id: String, @Body body: UpdateLocationRequest): Response<LocationDto>
    @GET("api/v1/locations/{id}/label") suspend fun label(@Path("id") id: String): Response<LocationLabelDto>

    @GET("api/v1/warehouses/{wid}/reports/shelf-stock")
    suspend fun report(@Path("wid") wid: String, @Query("from") from: String, @Query("to") to: String, @Query("productId") productId: String?): Response<ShelfStockReportDto>
    @GET("api/v1/warehouses/{wid}/reports/shelf-stock/sources")
    suspend fun reportSources(@Path("wid") wid: String, @Query("from") from: String, @Query("to") to: String, @Query("productId") productId: String?): Response<Page<ReceiptDto>>

    @POST("api/v1/warehouses/{wid}/reconciliations") suspend fun createRecon(@Path("wid") wid: String, @Body body: ReconciliationRequest): Response<ReconciliationRunDto>
    @GET("api/v1/warehouses/{wid}/reconciliations") suspend fun recons(@Path("wid") wid: String): Response<List<ReconciliationRunDto>>
    @GET("api/v1/reconciliations/{id}") suspend fun recon(@Path("id") id: String): Response<ReconciliationRunDto>
    @POST("api/v1/reconciliations/{id}/save") suspend fun saveRecon(@Path("id") id: String, @Body body: SaveReconciliationRequest): Response<ReconciliationRunDto>
    @GET("api/v1/warehouses/{wid}/reconciliations/server-pending")
    suspend fun serverPending(@Path("wid") wid: String, @Query("from") from: String, @Query("to") to: String): Response<List<ReceiptDto>>
}

/** Kết quả gọi API đã phân loại. NotSent: chắc chắn chưa tới máy chủ. MaybeSent: có thể đã tới (timeout/đứt kết nối). */
sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>
    data class Http(val status: Int, val problem: ProblemBody?) : ApiResult<Nothing>
    data class NotSent(val reason: String) : ApiResult<Nothing>
    data class MaybeSent(val reason: String) : ApiResult<Nothing>
}

suspend fun <T> apiCall(block: suspend () -> Response<T>): ApiResult<T> = try {
    val res = block()
    if (res.isSuccessful) {
        @Suppress("UNCHECKED_CAST")
        ApiResult.Ok(res.body() ?: Unit as T)
    } else {
        val problem = res.errorBody()?.string()?.let { runCatching { ApiJson.decodeFromString(ProblemBody.serializer(), it) }.getOrNull() }
        ApiResult.Http(res.code(), problem)
    }
} catch (e: UnknownHostException) {
    ApiResult.NotSent("UNKNOWN_HOST")
} catch (e: ConnectException) {
    ApiResult.NotSent("CONNECT_FAILED")
} catch (e: NoRouteToHostException) {
    ApiResult.NotSent("NO_ROUTE")
} catch (e: SSLHandshakeException) {
    ApiResult.NotSent("TLS_FAILED")
} catch (e: InterruptedIOException) {
    ApiResult.MaybeSent("TIMEOUT")
} catch (e: IOException) {
    ApiResult.MaybeSent("IO_ERROR")
}
