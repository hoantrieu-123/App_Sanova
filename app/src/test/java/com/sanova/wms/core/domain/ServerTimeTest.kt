package com.sanova.wms.core.domain

import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerTimeTest {
    private val expected = Instant.ofEpochSecond(1_763_188_854L, 588_123_400L) // 2025-11-15T06:40:54.5881234Z

    @Test
    fun parses_dotnet_offset_form_z_form_and_other_offsets() {
        assertEquals(expected, ServerTime.parse("2025-11-15T06:40:54.5881234+00:00")) // định dạng System.Text.Json
        assertEquals(expected, ServerTime.parse("2025-11-15T06:40:54.5881234Z"))
        assertEquals(expected, ServerTime.parse("2025-11-15T13:40:54.5881234+07:00"))
        assertEquals(Instant.ofEpochSecond(1_763_188_854L), ServerTime.parse("2025-11-15T06:40:54+00:00"))
    }

    @Test
    fun parse_or_null_returns_null_for_missing_or_invalid_values() {
        assertNull(ServerTime.parseOrNull(null))
        assertNull(ServerTime.parseOrNull("2025-11-15"))
        assertNull(ServerTime.parseOrNull("không phải ngày"))
    }

    /**
     * JVM chạy unit test (JDK 12+) chấp nhận `+00:00` trong Instant.parse, còn java.time desugar trên Android thì không,
     * nên không test hành vi nào bắt được lỗi này. Chặn ở mức mã nguồn: thời điểm từ máy chủ phải đi qua ServerTime.
     */
    @Test
    fun app_code_does_not_call_instant_parse_directly() {
        val sources = File("src/main/java")
        assertTrue("Không thấy mã nguồn tại ${sources.absolutePath}", sources.isDirectory)
        val offenders = sources.walk().filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> file.readLines().mapIndexedNotNull { i, line -> if ("Instant.parse(" in line) "${file.name}:${i + 1}" else null } }
            .toList()
        assertTrue("Dùng ServerTime.parse thay cho Instant.parse: $offenders", offenders.isEmpty())
    }
}
