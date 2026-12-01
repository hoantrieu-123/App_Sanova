package com.sanova.wms.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sanova.wms.R

/** Thông điệp theo mã lỗi ổn định (máy chủ hoặc kiểm tra cục bộ); tham số lấy từ params. */
@Composable
fun errorText(code: String?, params: Map<String, String> = emptyMap(), fallback: String? = null): String {
    fun p(vararg keys: String) = keys.firstNotNullOfOrNull { params[it] } ?: ""
    return when (code) {
        null -> fallback ?: ""
        "INVALID_CREDENTIALS" -> stringResource(R.string.err_invalid_credentials)
        "ACCOUNT_LOCKED" -> stringResource(R.string.err_account_locked)
        "ACCOUNT_TEMPORARILY_LOCKED" -> stringResource(R.string.err_account_temp_locked)
        "OFFLINE", "UNKNOWN_HOST", "CONNECT_FAILED", "NO_ROUTE" -> stringResource(R.string.err_offline)
        "TIMEOUT", "IO_ERROR" -> stringResource(R.string.err_timeout)
        "TLS_FAILED" -> stringResource(R.string.err_tls)
        "SESSION_EXPIRED", "UNAUTHENTICATED" -> stringResource(R.string.err_session_expired)
        "FORBIDDEN" -> stringResource(R.string.err_forbidden)
        "RATE_LIMITED" -> stringResource(R.string.err_rate_limited)
        "BOX_CODE_EXISTS" -> stringResource(R.string.err_box_code_exists, p("code"))
        "BOX_PREFIX_MISMATCH" -> stringResource(R.string.err_box_prefix_mismatch, p("code"), p("expectedPrefix", "prefix"))
        "BOX_NOT_FOUND" -> stringResource(R.string.err_box_not_found, p("code"))
        "BOX_NOT_ON_SHELF" -> stringResource(R.string.err_box_not_on_shelf, p("code"))
        "BOX_IN_OTHER_PENDING" -> stringResource(R.string.err_box_in_other_pending, p("code"), p("receipt"))
        "SOURCE_CHANGED" -> stringResource(R.string.err_source_changed, p("code"))
        "INSUFFICIENT_STOCK" -> stringResource(R.string.err_insufficient_stock, p("code"), p("currentPcs"))
        "LOCATION_FULL" -> stringResource(R.string.err_location_full, p("location", "locationCode"), p("free", "freeSlots"), p("need", "requiredSlots"))
        "LOCATION_INACTIVE" -> stringResource(R.string.err_location_inactive, p("location", "locationCode"))
        "LOCATION_REQUIRED", "LOCATION_NOT_FOUND" -> stringResource(R.string.err_location_required)
        "PRODUCT_NOT_ALLOWED" -> stringResource(R.string.err_product_not_allowed, p("location", "locationCode"))
        "PRODUCT_MISMATCH" -> stringResource(R.string.err_product_mismatch)
        "PRODUCT_NOT_FOUND" -> stringResource(R.string.err_product_required)
        "RETURN_EXCEEDS_ISSUED" -> stringResource(R.string.err_return_exceeds, p("remainingPcs"))
        "ORIGINAL_ISSUE_REQUIRED" -> stringResource(R.string.err_original_issue_required)
        "ISSUE_LINE_NOT_FOUND" -> stringResource(R.string.err_issue_line_not_found)
        "DEPENDENCY_NOT_COMMITTED" -> stringResource(R.string.err_dependency_waiting)
        "DEPENDENCY_REJECTED" -> stringResource(R.string.err_dependency_rejected)
        "IDEMPOTENCY_PAYLOAD_MISMATCH" -> stringResource(R.string.err_payload_mismatch)
        "INVALID_BOX_CODE" -> stringResource(R.string.err_invalid_box_code)
        "BOX_NUMBER_OUT_OF_RANGE" -> stringResource(R.string.err_box_number_range)
        "DUPLICATE_BOX_IN_RECEIPT" -> stringResource(R.string.err_duplicate_box, p("code"))
        "TOO_MANY_LINES" -> stringResource(R.string.err_too_many_lines, p("max"))
        "LINES_REQUIRED" -> stringResource(R.string.err_lines_required)
        "INVALID_QUANTITY" -> stringResource(R.string.err_invalid_quantity)
        "PCS_EXCEEDS_PACK_SIZE" -> stringResource(R.string.err_pcs_exceeds_pack)
        "INVALID_DATE", "INVALID_BUSINESS_DATE" -> stringResource(R.string.err_invalid_date)
        "REASON_REQUIRED" -> stringResource(R.string.err_reason_required)
        "DEPARTMENT_REQUIRED" -> stringResource(R.string.err_department_required)
        "SAME_LOCATION" -> stringResource(R.string.err_same_location)
        "FULL_BOX_NOT_AVAILABLE" -> stringResource(R.string.err_full_box_not_available)
        "CONTAINER_ON_SHELF" -> stringResource(R.string.err_container_on_shelf)
        "CONTAINER_MISMATCH" -> stringResource(R.string.err_container_mismatch)
        "CONTAINER_OVERFLOW" -> stringResource(R.string.err_container_overflow)
        "CONTAINER_LOCATION_MISMATCH" -> stringResource(R.string.err_container_location)
        "QUALITY_CONFIRMATION_REQUIRED" -> stringResource(R.string.err_quality_confirmation)
        "REPLACEMENT_NOT_ALLOWED" -> stringResource(R.string.err_replacement_not_allowed)
        "ORIGINAL_ALREADY_REPLACED" -> stringResource(R.string.err_original_replaced)
        "CANCELLED_BY_OWNER" -> stringResource(R.string.err_cancelled)
        "SNAPSHOT_CHANGED" -> stringResource(R.string.err_snapshot_changed)
        "CODE_EXISTS" -> stringResource(R.string.err_code_exists)
        "CAPACITY_BELOW_OCCUPANCY" -> stringResource(R.string.err_capacity_below)
        "LOCATION_OCCUPIED" -> stringResource(R.string.err_location_occupied)
        "SHELF_IN_USE" -> stringResource(R.string.err_shelf_in_use)
        "VERSION_CONFLICT" -> stringResource(R.string.err_version_conflict)
        "PROCESS_INTERRUPTED" -> stringResource(R.string.err_process_interrupted)
        "NOT_DRAFT" -> stringResource(R.string.err_not_draft)
        "BOX_MISMATCH" -> stringResource(R.string.err_box_mismatch)
        "RETURN_MODE_REQUIRED" -> stringResource(R.string.err_return_mode_required)
        "CONTAINER_REQUIRED" -> stringResource(R.string.err_container_required)
        "NOT_FOUND" -> stringResource(R.string.err_not_found)
        "VALIDATION_FAILED" -> stringResource(R.string.err_validation)
        else -> fallback ?: stringResource(R.string.err_generic, code)
    }
}

/** Cách xử lý gợi ý cho lỗi đồng bộ (đã xảy ra gì → ảnh hưởng → làm gì tiếp). */
@Composable
fun errorFix(code: String?): String = when (code) {
    "LOCATION_FULL", "LOCATION_INACTIVE", "PRODUCT_NOT_ALLOWED" -> stringResource(R.string.fix_location)
    "BOX_CODE_EXISTS", "DUPLICATE_BOX_IN_RECEIPT", "BOX_PREFIX_MISMATCH", "INVALID_BOX_CODE" -> stringResource(R.string.fix_box_code)
    "SOURCE_CHANGED", "BOX_NOT_ON_SHELF", "INSUFFICIENT_STOCK", "BOX_NOT_FOUND" -> stringResource(R.string.fix_source_changed)
    "RETURN_EXCEEDS_ISSUED", "FULL_BOX_NOT_AVAILABLE", "CONTAINER_ON_SHELF", "CONTAINER_OVERFLOW", "CONTAINER_MISMATCH" -> stringResource(R.string.fix_return)
    "DEPENDENCY_REJECTED" -> stringResource(R.string.fix_dependency)
    "CANCELLED_BY_OWNER" -> stringResource(R.string.fix_cancelled)
    else -> stringResource(R.string.fix_generic)
}
