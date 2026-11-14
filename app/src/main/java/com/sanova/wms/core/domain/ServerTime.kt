package com.sanova.wms.core.domain

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * Thời điểm ISO-8601 do máy chủ trả về. .NET ghi DateTimeOffset dạng `2026-11-15T06:40:54.5881234+00:00`, không phải `...Z`.
 *
 * Không dùng Instant.parse cho dữ liệu máy chủ: java.time được desugar trên Android (`j$.time`, theo JDK 11) chỉ nhận đuôi `Z`
 * và ném DateTimeParseException với `+00:00`. JDK 12+ chạy unit test lại chấp nhận cả hai, nên lỗi chỉ lộ trên máy thật
 * (đã gặp: crash ngay sau khi đăng nhập thành công). ISO_OFFSET_DATE_TIME nhận cả `Z` lẫn `+hh:mm` trên mọi phiên bản.
 */
object ServerTime {
    fun parse(value: String): Instant = OffsetDateTime.parse(value.trim(), DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()

    fun parseOrNull(value: String?): Instant? = value?.let { runCatching { parse(it) }.getOrNull() }
}
