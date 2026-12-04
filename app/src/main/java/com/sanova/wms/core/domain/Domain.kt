package com.sanova.wms.core.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Loại phiếu; giá trị wire khớp API. */
enum class ReceiptType(val wire: String, val prefix: String) {
    INBOUND("INBOUND", "NK"),
    ISSUE("ISSUE", "XK"),
    TRANSFER("TRANSFER", "DC"),
    RETURN("RETURN", "HH");

    companion object {
        fun fromWire(value: String): ReceiptType = entries.firstOrNull { it.wire == value } ?: INBOUND
    }
}

/** Trạng thái nghiệp vụ của phiếu (tách khỏi trạng thái truyền gửi). */
enum class BusinessStatus { DRAFT, PENDING_SYNC, SYNCED, NEEDS_ACTION }

/**
 * Trạng thái truyền gửi. UNKNOWN_RESULT = "Chờ xác minh": chưa kết luận trên thiết bị,
 * không phải bằng chứng thất bại.
 */
enum class TransportState { NONE, READY, SENDING, UNKNOWN_RESULT, RETRY_WAIT, BLOCKED, DONE }

enum class Role { EMPLOYEE, TEAM_LEADER;
    companion object { fun fromWire(v: String) = if (v == "TEAM_LEADER") TEAM_LEADER else EMPLOYEE }
}

object BoxStates {
    const val ON_SHELF = "ON_SHELF"
    const val ISSUED = "ISSUED"
}

enum class ReturnMode { FULL_BOX, LOOSE }

enum class ContainerKind { ORIGINAL, EXISTING, NEW }

object Limits {
    const val MAX_LINES_PER_RECEIPT = 200
    const val MAX_PCS = 100_000
    const val MAX_PACK = 10_000
    const val MAX_REASON = 500
}

/** Quy cách (PCS/box) chọn nhanh ở mọi ô quy cách; giá trị khác vẫn gõ tay được (1–[Limits.MAX_PACK]). */
object PackSizes {
    val common = listOf(48, 50)

    /** Ô quy cách đã nhập: null khi trống, không phải số hoặc ngoài 1–[Limits.MAX_PACK]. */
    fun parse(input: String): Int? = input.toIntOrNull()?.takeIf { it in 1..Limits.MAX_PACK }
}

/** Ngày nghiệp vụ theo múi giờ kho; không theo giờ điện thoại của người dùng. */
object BusinessCalendar {
    const val DEFAULT_ZONE = "Asia/Manila"
    fun today(zone: String?, now: Instant = Instant.now()): LocalDate =
        now.atZone(ZoneId.of(zone ?: DEFAULT_ZONE)).toLocalDate()
}

/** Mã box = tiền tố + số thứ tự; chuẩn hóa độ đệm ≥ 3 chữ số (LA0001 ≡ LA001). */
data class BoxCode(val prefix: String, val number: Int) {
    val value: String get() = prefix + number.toString().padStart(MIN_DIGITS, '0')
    override fun toString(): String = value
    fun withNumber(n: Int) = copy(number = n)

    companion object {
        const val MIN_NUMBER = 1
        const val MAX_NUMBER = 9999
        const val MIN_DIGITS = 3
        private const val MAX_RAW = 16
        private val PATTERN = Regex("^([A-Z]{1,4})(\\d{1,6})$")

        fun normalizeRaw(raw: String): String = raw.filterNot { it.isWhitespace() }.uppercase()

        fun parse(raw: String?): BoxCodeResult {
            if (raw.isNullOrBlank() || raw.length > MAX_RAW * 2) return BoxCodeResult.Err(ErrorCodes.INVALID_BOX_CODE)
            val n = normalizeRaw(raw)
            if (n.length > MAX_RAW) return BoxCodeResult.Err(ErrorCodes.INVALID_BOX_CODE)
            val m = PATTERN.matchEntire(n) ?: return BoxCodeResult.Err(ErrorCodes.INVALID_BOX_CODE)
            val number = m.groupValues[2].toIntOrNull() ?: return BoxCodeResult.Err(ErrorCodes.BOX_NUMBER_OUT_OF_RANGE)
            if (number < MIN_NUMBER || number > MAX_NUMBER) return BoxCodeResult.Err(ErrorCodes.BOX_NUMBER_OUT_OF_RANGE)
            return BoxCodeResult.Ok(BoxCode(m.groupValues[1], number))
        }

        fun parseOrNull(raw: String?): BoxCode? = (parse(raw) as? BoxCodeResult.Ok)?.code
    }
}

sealed interface BoxCodeResult {
    data class Ok(val code: BoxCode) : BoxCodeResult
    data class Err(val error: String) : BoxCodeResult
}

/** Mã cuối = số đầu + N − 1. Ví dụ LA040 + 4 → LA040..LA043; C020 + 20 → C039. */
object BoxCodeRange {
    fun generate(first: BoxCode, count: Int, maxLines: Int = Limits.MAX_LINES_PER_RECEIPT): RangeResult {
        if (count <= 0) return RangeResult.Err(ErrorCodes.INVALID_QUANTITY)
        if (count > maxLines) return RangeResult.Err(ErrorCodes.TOO_MANY_LINES)
        val last = first.number.toLong() + count - 1
        if (last > BoxCode.MAX_NUMBER) return RangeResult.Err(ErrorCodes.BOX_NUMBER_OUT_OF_RANGE)
        return RangeResult.Ok((0 until count).map { first.withNumber(first.number + it) })
    }
}

sealed interface RangeResult {
    data class Ok(val codes: List<BoxCode>) : RangeResult {
        val first get() = codes.first()
        val last get() = codes.last()
    }
    data class Err(val error: String) : RangeResult
}

/** Mã lỗi ổn định (khớp API) để dịch thông điệp theo mã. */
object ErrorCodes {
    const val BOX_CODE_EXISTS = "BOX_CODE_EXISTS"
    const val BOX_NOT_FOUND = "BOX_NOT_FOUND"
    const val SOURCE_CHANGED = "SOURCE_CHANGED"
    const val INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK"
    const val LOCATION_FULL = "LOCATION_FULL"
    const val LOCATION_INACTIVE = "LOCATION_INACTIVE"
    const val PRODUCT_NOT_ALLOWED = "PRODUCT_NOT_ALLOWED"
    const val RETURN_EXCEEDS_ISSUED = "RETURN_EXCEEDS_ISSUED"
    const val ORIGINAL_ISSUE_REQUIRED = "ORIGINAL_ISSUE_REQUIRED"
    const val VERSION_CONFLICT = "VERSION_CONFLICT"
    const val DEPENDENCY_NOT_COMMITTED = "DEPENDENCY_NOT_COMMITTED"
    const val DEPENDENCY_REJECTED = "DEPENDENCY_REJECTED"
    const val IDEMPOTENCY_PAYLOAD_MISMATCH = "IDEMPOTENCY_PAYLOAD_MISMATCH"
    const val FORBIDDEN = "FORBIDDEN"
    const val UNAUTHENTICATED = "UNAUTHENTICATED"
    const val SESSION_EXPIRED = "SESSION_EXPIRED"
    const val INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    const val ACCOUNT_LOCKED = "ACCOUNT_LOCKED"
    const val ACCOUNT_TEMPORARILY_LOCKED = "ACCOUNT_TEMPORARILY_LOCKED"
    const val INVALID_BOX_CODE = "INVALID_BOX_CODE"
    const val BOX_PREFIX_MISMATCH = "BOX_PREFIX_MISMATCH"
    const val BOX_NUMBER_OUT_OF_RANGE = "BOX_NUMBER_OUT_OF_RANGE"
    const val DUPLICATE_BOX_IN_RECEIPT = "DUPLICATE_BOX_IN_RECEIPT"
    const val TOO_MANY_LINES = "TOO_MANY_LINES"
    const val INVALID_QUANTITY = "INVALID_QUANTITY"
    const val PCS_EXCEEDS_PACK_SIZE = "PCS_EXCEEDS_PACK_SIZE"
    const val CANCELLED_BY_OWNER = "CANCELLED_BY_OWNER"
    const val SNAPSHOT_CHANGED = "SNAPSHOT_CHANGED"
    const val CAPACITY_BELOW_OCCUPANCY = "CAPACITY_BELOW_OCCUPANCY"
    const val LOCATION_OCCUPIED = "LOCATION_OCCUPIED"
    const val CODE_EXISTS = "CODE_EXISTS"
    const val CONTAINER_ON_SHELF = "CONTAINER_ON_SHELF"
    const val CONTAINER_OVERFLOW = "CONTAINER_OVERFLOW"
    const val CONTAINER_MISMATCH = "CONTAINER_MISMATCH"
    const val NOT_FOUND = "NOT_FOUND"
}
