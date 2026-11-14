package com.sanova.wms.core.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** Kết quả đọc QR có kiểu; không tự điền mọi văn bản vào một ô. */
sealed interface QrResult {
    data class Box(val code: BoxCode) : QrResult
    /** Nhãn cũ ba dòng — chỉ là thông tin ứng viên, phải xác nhận theo danh mục/cache/máy chủ. */
    data class LegacyLabel(val sequence: String, val scentName: String, val code: BoxCode, val labelDate: LocalDate?) : QrResult
    data class TypedBox(val warehouseCode: String?, val boxId: String?, val code: BoxCode) : QrResult
    data class Location(val warehouseCode: String?, val locationId: String, val code: String?) : QrResult
    data class Product(val productCode: String) : QrResult
    data class Invalid(val reason: String) : QrResult
}

object QrParser {
    const val MAX_LENGTH = 512
    private val json = Json { ignoreUnknownKeys = true }
    private val dateFormats = listOf("dd/MM/uuuu", "d/M/uuuu").map {
        DateTimeFormatter.ofPattern(it).withResolverStyle(ResolverStyle.STRICT)
    }

    fun parse(raw: String?): QrResult {
        if (raw.isNullOrBlank()) return QrResult.Invalid("EMPTY")
        if (raw.length > MAX_LENGTH) return QrResult.Invalid("TOO_LONG")
        if (raw.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) return QrResult.Invalid("INVALID_CHARS")
        val text = raw.trim()
        // Không mở URL, không tải script hay chạy nội dung trong QR.
        if (text.startsWith("http://", true) || text.startsWith("https://", true)) return QrResult.Invalid("URL_NOT_ALLOWED")
        if (text.startsWith("{")) return parseTyped(text)
        if (text.contains('\n') || text.contains('\r')) return parseLegacy(text)
        return when (val r = BoxCode.parse(text)) {
            is BoxCodeResult.Ok -> QrResult.Box(r.code)
            is BoxCodeResult.Err -> QrResult.Invalid("UNRECOGNIZED")
        }
    }

    private fun parseTyped(text: String): QrResult = try {
        val obj: JsonObject = json.parseToJsonElement(text).jsonObject
        val v = (obj["v"] as? JsonPrimitive)?.intOrNull
        if (v != 1) QrResult.Invalid("UNSUPPORTED_VERSION")
        else {
            fun str(k: String) = (obj[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val code = str("c")
            when (str("t")?.uppercase()) {
                "BOX" -> BoxCode.parseOrNull(code)?.let { QrResult.TypedBox(str("w"), str("id"), it) } ?: QrResult.Invalid("INVALID_BOX_CODE")
                "LOC" -> str("id")?.let { QrResult.Location(str("w"), it, code) } ?: QrResult.Invalid("MISSING_ID")
                "PRD" -> if (code.isNullOrBlank()) QrResult.Invalid("MISSING_CODE") else QrResult.Product(code.trim().uppercase())
                else -> QrResult.Invalid("UNKNOWN_TYPE")
            }
        }
    } catch (e: Exception) {
        QrResult.Invalid("MALFORMED_JSON")
    }

    private fun parseLegacy(text: String): QrResult {
        val lines = text.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size !in 2..4) return QrResult.Invalid("UNRECOGNIZED")
        var sequence = ""
        var scent: String? = null
        var code: BoxCode? = null
        var date: LocalDate? = null
        for (line in lines) {
            when {
                line.startsWith("STT", true) -> sequence = line.substringAfter(':').trim()
                line.startsWith("Date", true) || line.startsWith("Ngày", true) -> {
                    val value = line.substringAfter(':').trim()
                    date = dateFormats.firstNotNullOfOrNull { f ->
                        try { LocalDate.parse(value, f) } catch (e: DateTimeParseException) { null }
                    } ?: return QrResult.Invalid("INVALID_DATE")
                }
                else -> {
                    val parts = line.split(' ').filter { it.isNotEmpty() }
                    val candidate = if (parts.size >= 2) BoxCode.parseOrNull(parts.last()) else null
                    if (candidate == null) return QrResult.Invalid("UNRECOGNIZED")
                    code = candidate
                    scent = parts.dropLast(1).joinToString(" ").uppercase()
                }
            }
        }
        val c = code ?: return QrResult.Invalid("UNRECOGNIZED")
        return QrResult.LegacyLabel(sequence, scent ?: return QrResult.Invalid("UNRECOGNIZED"), c, date)
    }
}

/** Loại mã được chấp nhận cho từng trường (§8.2): tránh từ chối nhãn box hợp lệ khi mục đích là lấy sản phẩm. */
enum class ScanTarget {
    /** Nhập mới: nhãn box (thuần/cũ/mới) — box chưa tồn tại là hợp lệ. */
    NEW_BOX,
    /** Xuất/điều chuyển/tra cứu/hoàn: box thực đã có. */
    EXISTING_BOX,
    /** Trường Vị trí: chỉ QR vị trí. */
    LOCATION,
    /** Trường Sản phẩm: QR sản phẩm hoặc suy ra từ nhãn box. */
    PRODUCT;

    fun accepts(r: QrResult): Boolean = when (this) {
        NEW_BOX, EXISTING_BOX -> r is QrResult.Box || r is QrResult.LegacyLabel || r is QrResult.TypedBox
        LOCATION -> r is QrResult.Location
        PRODUCT -> r is QrResult.Product || r is QrResult.Box || r is QrResult.LegacyLabel || r is QrResult.TypedBox
    }
}

fun QrResult.boxCodeOrNull(): BoxCode? = when (this) {
    is QrResult.Box -> code
    is QrResult.LegacyLabel -> code
    is QrResult.TypedBox -> code
    else -> null
}
