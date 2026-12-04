@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sanova.wms.feature.returns

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.sanova.wms.R
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.ReceiptLineEntity
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.CompleteResult
import com.sanova.wms.core.data.repo.Issue
import com.sanova.wms.core.data.repo.OnlineRepository
import com.sanova.wms.core.data.repo.ReceiptRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BoxCode
import com.sanova.wms.core.domain.BusinessCalendar
import com.sanova.wms.core.domain.ContainerKind
import com.sanova.wms.core.domain.ErrorCodes
import com.sanova.wms.core.domain.Limits
import com.sanova.wms.core.domain.PackSizes
import com.sanova.wms.core.domain.ProjectedBox
import com.sanova.wms.core.domain.ReturnMode
import com.sanova.wms.feature.inbound.issueText
import com.sanova.wms.feature.scan.ScanHit
import com.sanova.wms.feature.scan.ScanPurpose
import com.sanova.wms.feature.scan.ScanResultEffect
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.ConfirmDialog
import com.sanova.wms.ui.components.DateInput
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NumberInput
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PackSizeField
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.Pill
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.SanovaChip
import com.sanova.wms.ui.components.ScentBoxIcon
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.SelectorField
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.UnsavedChangesDialog
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.components.pcsText
import com.sanova.wms.ui.nav.Routes
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Dòng xuất gốc có thể hoàn. pendingPcs = đang chờ hoàn ở phiếu khác trên máy + đã thêm trong phiếu này. */
data class ReturnCandidate(
    val issueLineId: String,
    val receiptNumber: String,
    val issueDate: String,
    val boxId: String,
    val boxCode: String,
    val productId: String,
    val productCode: String,
    val departmentId: String?,
    val departmentName: String?,
    val packSize: Int,
    val issuedPcs: Int,
    val returnedPcs: Int,
    val pendingPcs: Int,
) {
    val remainingPcs: Int get() = (issuedPcs - returnedPcs - pendingPcs).coerceAtLeast(0)
}

data class DestOption(val location: LocationEntity, val free: Int, val reason: Int?)

/**
 * UC hoàn hàng (F03): luôn gắn dòng xuất gốc; chọn Nguyên box / Hàng lẻ; thùng nhận: thùng gốc (đang không ở trên kệ),
 * gộp vào thùng cùng sản phẩm + lô đang trên kệ (không tăng chỗ), hoặc thùng mới có mã riêng. Máy chủ kiểm tra lại toàn bộ khi đồng bộ.
 */
@HiltViewModel
class ReturnViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: ReceiptRepository,
    private val online: OnlineRepository,
    catalog: CatalogRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    val localId: String = savedState["localId"] ?: ""
    private val active = session.active
    private val wid = active?.warehouse?.warehouseId ?: ""
    val creator = "${active?.account?.employeeCode ?: ""} · ${active?.account?.displayName ?: ""}"
    val today: LocalDate = BusinessCalendar.today(active?.warehouse?.timeZone)
    val isOnline = connectivity.online
    val receipt = repo.receipt(localId).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val lines = repo.lines(localId).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val departments = catalog.departments(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val projection = catalog.projection(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val cachedIssueLines = catalog.issueLines(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var reason by mutableStateOf("")
        private set
    var codeInput by mutableStateOf("")
    var searching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var candidates by mutableStateOf<List<ReturnCandidate>?>(null)
        private set
    var fromCache by mutableStateOf(false)
        private set
    var chosen by mutableStateOf<ReturnCandidate?>(null)
        private set
    var mode by mutableStateOf<ReturnMode?>(null)
        private set
    var pcsInput by mutableStateOf("")
    var kind by mutableStateOf<ContainerKind?>(null)
        private set
    var containerBoxId by mutableStateOf<String?>(null)
    var newCodeInput by mutableStateOf("")
    /** Quy cách (PCS/box) của thùng mới: mặc định bằng quy cách thùng gốc; chọn 48 / 50 hoặc gõ số khác. */
    var newPackInput by mutableStateOf("")
    var destinationId by mutableStateOf<String?>(null)
    var lineNote by mutableStateOf("")
    var issues by mutableStateOf<List<Issue>>(emptyList())
        private set
    private val issueRefs = mutableMapOf<String, String>()
    /** Dòng duy nhất của form trong phiếu (giữ id khi mở lại nháp để ghi đè đúng dòng). */
    private var ownLineId: String = UUID.randomUUID().toString()
    private var newContainerId: String = UUID.randomUUID().toString()
    private var restoreLine: ReceiptLineEntity? = null
    private var attached = false
    private var lastSearchedCode: String? = null
    private var searchJob: Job? = null
    private var loaded = false
    private var persistJob: Job? = null

    init {
        viewModelScope.launch {
            val r = receipt.first { it != null }!!
            reason = r.reason
            loaded = true
        }
    }

    fun issueRef(issueLineId: String?): String? = issueLineId?.let { id -> issueRefs[id] ?: cachedIssueLines.value.firstOrNull { it.issueLineId == id }?.receiptNumber }

    fun onCodeScanned(hits: List<ScanHit>) {
        val raw = hits.firstOrNull()?.code ?: return
        searchJob?.cancel()
        codeInput = BoxCode.parseOrNull(raw)?.value ?: raw
        lastSearchedCode = BoxCode.parseOrNull(raw)?.value
        search()
    }

    /** Gõ mã box: tự tìm dòng xuất khi mã hợp lệ (sau 0,6 giây ngừng gõ); mockup không có nút "Tìm". */
    fun onCodeInput(v: String) {
        codeInput = v.uppercase().take(16)
        searchJob?.cancel()
        val code = BoxCode.parseOrNull(codeInput)?.value ?: return
        if (code == lastSearchedCode) return
        searchJob = viewModelScope.launch {
            delay(600)
            lastSearchedCode = code
            search()
        }
    }

    fun search() = viewModelScope.launch {
        searchError = null; candidates = null; chosen = null; resetLine()
        val code = BoxCode.parseOrNull(codeInput)?.value
        if (code == null) { searchError = ErrorCodes.INVALID_BOX_CODE; return@launch }
        codeInput = code
        searching = true
        val proj = projection.value
        val draft = repo.linesNow(localId)
        fun pending(id: String) = (proj?.pendingReturned?.get(id) ?: 0) +
            draft.filter { it.originalIssueLineId == id && it.lineId != ownLineId }.sumOf { it.actualPcs }
        val productCodes = products.value.associate { it.id to it.canonicalCode }
        val deptNames = departments.value.associate { it.id to it.name }
        val list: List<ReturnCandidate>? = when (val r = online.returnable(wid, code)) {
            is ApiResult.Ok -> {
                fromCache = false
                r.value.map { d ->
                    val l = d.line
                    ReturnCandidate(l.issueLineId, l.receiptNumber, l.issueDate, l.boxId, l.boxCode, l.productId, productCodes[l.productId] ?: "",
                        l.departmentId, d.departmentName ?: l.departmentId?.let { deptNames[it] }, l.packSize, l.issuedPcs, l.returnedPcs, pending(l.issueLineId))
                }
            }
            is ApiResult.Http -> { searchError = r.problem?.code ?: "HTTP_${r.status}"; null }
            else -> {
                // Ngoại tuyến: dùng dòng xuất trong cache đã xác nhận (có mốc thời gian); máy chủ kiểm tra lại khi gửi.
                fromCache = true
                cachedIssueLines.value.filter { it.boxCode == code }.map { l ->
                    ReturnCandidate(l.issueLineId, l.receiptNumber, l.issueDate, l.boxId, l.boxCode, l.productId, productCodes[l.productId] ?: "",
                        l.departmentId, l.departmentId?.let { deptNames[it] }, l.packSize, l.issuedPcs, l.returnedPcs, pending(l.issueLineId))
                }
            }
        }
        searching = false
        list?.forEach { issueRefs[it.issueLineId] = it.receiptNumber }
        candidates = list?.sortedByDescending { it.issueDate }
        val saved = restoreLine
        restoreLine = null
        // Mở lại nháp: chọn đúng dòng xuất đã lưu rồi điền lại dữ liệu; không có thì tự chọn khi chỉ còn một dòng xuất hoàn được.
        val match = saved?.let { s -> candidates?.firstOrNull { it.issueLineId == s.originalIssueLineId }?.let { it to s } }
        if (match != null) {
            choose(match.first)
            applySaved(match.second)
        } else candidates?.filter { it.remainingPcs > 0 }?.singleOrNull()?.let { choose(it) }
    }

    fun choose(c: ReturnCandidate) {
        chosen = c
        resetLine()
        // Mặc định Hàng lẻ, nhận về thùng gốc khi thùng gốc đang không ở trên kệ; người dùng đổi được.
        mode = ReturnMode.LOOSE
        if (originalBlocker(c) == null) kind = ContainerKind.ORIGINAL
        // Mặc định bộ phận hoàn = bộ phận đã nhận ở dòng xuất gốc; người dùng vẫn đổi được.
        if (receipt.value?.departmentId == null && c.departmentId != null) setDepartment(c.departmentId)
    }

    private fun resetLine() {
        mode = null; pcsInput = ""; kind = null; containerBoxId = null; newCodeInput = ""; newPackInput = ""; destinationId = null; lineNote = ""
    }

    fun originalBox(c: ReturnCandidate): ProjectedBox? = projection.value?.boxes?.get(c.boxId)

    /** null = dùng được thùng gốc; khác null = lý do (string res). */
    fun originalBlocker(c: ReturnCandidate): Int? = when {
        originalBox(c)?.onShelf == true -> R.string.return_original_on_shelf
        otherLines().any { it.containerKind == ContainerKind.ORIGINAL.name && it.sourceBoxId == c.boxId } -> R.string.return_original_used
        else -> null
    }

    fun fullBoxBlocker(c: ReturnCandidate): Int? = when {
        c.returnedPcs > 0 || c.pendingPcs > 0 -> R.string.return_full_blocked_partial
        else -> originalBlocker(c)
    }

    fun chooseMode(m: ReturnMode) {
        val c = chosen ?: return
        mode = m
        if (m == ReturnMode.FULL_BOX) { pcsInput = c.issuedPcs.toString(); chooseKind(ContainerKind.ORIGINAL) } else if (pcsInput.isEmpty()) pcsInput = ""
    }

    fun chooseKind(k: ContainerKind) {
        kind = k
        containerBoxId = null
        if (k == ContainerKind.EXISTING) destinationId = null
        if (k == ContainerKind.NEW && newPackInput.isEmpty()) newPackInput = chosen?.packSize?.toString() ?: ""
    }

    /** Quy cách ghi cho dòng hoàn: thùng mới theo ô "Quy cách thùng mới" (ô chưa hợp lệ thì tạm giữ quy cách gốc), còn lại theo thùng gốc. */
    private fun linePackSize(c: ReturnCandidate, k: ContainerKind?): Int =
        if (k == ContainerKind.NEW) PackSizes.parse(newPackInput) ?: c.packSize else c.packSize

    fun pcs(): Int = pcsInput.toIntOrNull() ?: 0

    private fun addingInto(boxId: String): Int =
        otherLines().filter { it.containerKind == ContainerKind.EXISTING.name && it.containerBoxId == boxId }.sumOf { it.actualPcs }

    fun roomIn(pb: ProjectedBox): Int = pb.box.packSize - pb.box.onShelfPcs - addingInto(pb.box.id)

    /** Thùng đang trên kệ cùng sản phẩm + lô (đã xác nhận, không thuộc phiếu chờ) để gộp hàng lẻ. */
    fun existingOptions(c: ReturnCandidate): List<ProjectedBox> {
        val p = projection.value ?: return emptyList()
        val batch = originalBox(c)?.box?.batchId
        return p.boxes.values.filter { pb ->
            pb.onShelf && !pb.isProjected && pb.box.productId == c.productId && (batch == null || pb.box.batchId == batch) && pb.box.id !in p.lockedBy
        }.sortedBy { it.box.boxCode }
    }

    fun destinationOptions(c: ReturnCandidate): List<DestOption> {
        val p = projection.value
        val draftSlots = otherLines().filter { it.containerKind != ContainerKind.EXISTING.name }.groupingBy { it.destLocationId }.eachCount()
        return locations.value.map { l ->
            val free = (p?.free(l) ?: (l.capacitySlots - l.occupiedSlots)) - (draftSlots[l.id] ?: 0)
            val allowed = l.allowedProductIds.isBlank() || c.productId in l.allowedProductIds.split(',')
            DestOption(l, free, when {
                !l.active -> R.string.location_inactive
                !allowed -> R.string.location_product_not_allowed
                free < 1 -> R.string.location_no_free_slot
                else -> null
            })
        }
    }

    /** Các dòng khác của phiếu (nháp cũ có nhiều dòng); dòng của form không tính vào chỗ trống/thùng/PCS đang chờ. */
    private fun otherLines(): List<ReceiptLineEntity> = lines.value.filter { it.lineId != ownLineId }

    /**
     * Lỗi của dòng hoàn đang soạn. Tính lại theo dữ liệu hiện tại mỗi lần vẽ, nên người dùng sửa ô nào thì lỗi ô đó mất ngay
     * (trước đây lỗi chỉ tính khi bấm "Thêm dòng hoàn" và còn nguyên sau khi sửa).
     */
    fun lineIssues(): Map<String, Issue> {
        val c = chosen ?: return emptyMap()
        val errs = mutableMapOf<String, Issue>()
        val m = mode
        val k = kind
        val pcs = pcs()
        if (m == null) errs["mode"] = Issue("RETURN_MODE_REQUIRED", "mode")
        if (pcs <= 0) errs["pcs"] = Issue(ErrorCodes.INVALID_QUANTITY, "pcs")
        else if (pcs > c.remainingPcs) errs["pcs"] = Issue(ErrorCodes.RETURN_EXCEEDS_ISSUED, "pcs", params = mapOf("remainingPcs" to "${c.remainingPcs}"))
        val product = products.value.firstOrNull { it.id == c.productId }
        when (k) {
            null -> errs["container"] = Issue("CONTAINER_REQUIRED", "container")
            ContainerKind.ORIGINAL -> {
                if (originalBlocker(c) != null) errs["container"] = Issue(ErrorCodes.CONTAINER_ON_SHELF, "container")
                if (pcs > c.packSize) errs["pcs"] = Issue(ErrorCodes.CONTAINER_OVERFLOW, "pcs")
            }
            ContainerKind.EXISTING -> {
                val pb = containerBoxId?.let { projection.value?.boxes?.get(it) }
                if (pb == null || !pb.onShelf) errs["container"] = Issue("CONTAINER_REQUIRED", "container")
                else {
                    if (pcs > roomIn(pb)) errs["pcs"] = Issue(ErrorCodes.CONTAINER_OVERFLOW, "pcs")
                    if (locations.value.none { it.id == pb.box.locationId }) errs["container"] = Issue("LOCATION_REQUIRED", "container")
                }
            }
            ContainerKind.NEW -> {
                val parsed = BoxCode.parseOrNull(newCodeInput)
                when {
                    parsed == null -> errs["newCode"] = Issue(ErrorCodes.INVALID_BOX_CODE, "newCode")
                    product != null && parsed.prefix != product.boxPrefix ->
                        errs["newCode"] = Issue(ErrorCodes.BOX_PREFIX_MISMATCH, "newCode", params = mapOf("code" to parsed.value, "prefix" to product.boxPrefix))
                    projection.value?.byCode(parsed.value) != null || otherLines().any { it.newBoxCode == parsed.value } ->
                        errs["newCode"] = Issue(ErrorCodes.BOX_CODE_EXISTS, "newCode", params = mapOf("code" to parsed.value))
                }
                val pack = PackSizes.parse(newPackInput)
                if (pack == null) errs["pack"] = Issue("INVALID_PACK_SIZE", "pack")
                else if (pcs > pack) errs["pcs"] = Issue(ErrorCodes.CONTAINER_OVERFLOW, "pcs")
            }
        }
        if (k == ContainerKind.ORIGINAL || k == ContainerKind.NEW) {
            val opt = destinationOptions(c).firstOrNull { it.location.id == destinationId }
            when {
                opt == null -> errs["destination"] = Issue("LOCATION_REQUIRED", "destination")
                opt.reason == R.string.location_inactive -> errs["destination"] = Issue(ErrorCodes.LOCATION_INACTIVE, "destination", params = mapOf("location" to opt.location.code))
                opt.reason == R.string.location_product_not_allowed -> errs["destination"] = Issue(ErrorCodes.PRODUCT_NOT_ALLOWED, "destination", params = mapOf("location" to opt.location.code))
                opt.reason != null -> errs["destination"] = Issue(ErrorCodes.LOCATION_FULL, "destination",
                    params = mapOf("location" to opt.location.code, "free" to "${opt.free.coerceAtLeast(0)}", "need" to "1"))
            }
        }
        if (m == ReturnMode.FULL_BOX && (fullBoxBlocker(c) != null || pcs != c.issuedPcs || k != ContainerKind.ORIGINAL)) {
            errs["mode"] = Issue("FULL_BOX_NOT_AVAILABLE", "mode")
        }
        return errs
    }

    /** Dòng hoàn dựng từ dữ liệu đang nhập (thẻ "Thông tin box" và bản lưu nháp dùng chung); null khi chưa có box. */
    fun previewLine(): ReceiptLineEntity? {
        val c = chosen ?: return null
        val k = kind
        val existing = if (k == ContainerKind.EXISTING) containerBoxId?.let { projection.value?.boxes?.get(it) } else null
        val dest = when (k) {
            null -> null
            ContainerKind.EXISTING -> existing?.box?.locationId?.let { id -> locations.value.firstOrNull { it.id == id } }
            else -> destinationId?.let { id -> locations.value.firstOrNull { it.id == id } }
        }
        val src = originalBox(c)?.box
        return ReceiptLineEntity(
            lineId = ownLineId, receiptLocalId = localId, groupId = null, lineNo = 0, productId = c.productId,
            productCode = c.productCode, boxId = null, boxCode = c.boxCode, batchId = src?.batchId, receivedDate = src?.receivedDate,
            externalBatchCode = src?.externalBatchCode, shelvedDate = null, sourceLocationId = null, sourceLocationCode = null,
            destLocationId = dest?.id, destLocationCode = dest?.code, packSize = linePackSize(c, k), actualPcs = pcs(), returnMode = mode?.name,
            originalIssueLineId = c.issueLineId, sourceBoxId = c.boxId, containerKind = k?.name,
            containerBoxId = when (k) { ContainerKind.EXISTING -> existing?.box?.id; ContainerKind.NEW -> newContainerId; else -> null },
            newBoxCode = if (k == ContainerKind.NEW) BoxCode.parseOrNull(newCodeInput)?.value else null,
            boxVersion = null, afterOperationId = null, note = lineNote.trim().ifEmpty { null }, errorCode = null, errorMessage = null,
        )
    }

    /**
     * Gọi một lần từ màn form. Mở lại nháp: khôi phục box và dữ liệu đã nhập từ dòng đã lưu. Sau đó mọi thay đổi được lưu tự động
     * (0,3 giây sau lần sửa cuối) vào đúng một dòng của phiếu — không còn bước "Thêm dòng hoàn".
     */
    fun attachForm() {
        if (attached) return
        attached = true
        viewModelScope.launch {
            receipt.first { it != null }
            repo.linesNow(localId).firstOrNull()?.let { saved ->
                ownLineId = saved.lineId
                if (saved.containerKind == ContainerKind.NEW.name) saved.containerBoxId?.let { newContainerId = it }
                restoreLine = saved
                codeInput = saved.boxCode
                lastSearchedCode = saved.boxCode
                search().join()
            }
            snapshotFlow { previewLine() }.drop(1).collectLatest { line ->
                delay(300)
                if (line != null) repo.saveReturnLine(localId, line)
            }
        }
    }

    private fun applySaved(l: ReceiptLineEntity) {
        mode = l.returnMode?.let { m -> ReturnMode.entries.firstOrNull { it.name == m } }
        pcsInput = l.actualPcs.takeIf { it > 0 }?.toString() ?: ""
        kind = l.containerKind?.let { k -> ContainerKind.entries.firstOrNull { it.name == k } }
        containerBoxId = if (kind == ContainerKind.EXISTING) l.containerBoxId else null
        newCodeInput = if (kind == ContainerKind.NEW) l.newBoxCode ?: "" else ""
        newPackInput = if (kind == ContainerKind.NEW) l.packSize.toString() else ""
        destinationId = if (kind == ContainerKind.EXISTING) null else l.destLocationId
        lineNote = l.note ?: ""
    }

    fun removeLine(lineId: String) = viewModelScope.launch { repo.deleteLines(localId, listOf(lineId)) }

    fun setDepartment(id: String) = viewModelScope.launch { repo.updateDraft(localId) { it.copy(departmentId = id) } }
    fun setDate(d: LocalDate) = viewModelScope.launch { repo.updateDraft(localId) { it.copy(businessDate = d.toString()) } }
    fun setEligibility(v: Boolean) = viewModelScope.launch { repo.updateDraft(localId) { it.copy(eligibilityConfirmed = v) } }

    fun onReason(v: String) {
        reason = v.take(Limits.MAX_REASON)
        if (!loaded) return
        persistJob?.cancel()
        persistJob = viewModelScope.launch { delay(400); repo.updateDraft(localId) { it.copy(reason = reason) } }
    }

    fun flush(then: () -> Unit) = viewModelScope.launch {
        persistJob?.cancel()
        if (loaded) repo.updateDraft(localId) { it.copy(reason = reason) }
        previewLine()?.let { repo.saveReturnLine(localId, it) }
        then()
    }

    fun complete(onSaved: () -> Unit) = viewModelScope.launch {
        persistJob?.cancel()
        if (loaded) repo.updateDraft(localId) { it.copy(reason = reason) }
        val proj = projection.value ?: return@launch
        when (val r = repo.complete(localId, proj, locations.value.associateBy { it.id })) {
            is CompleteResult.Saved -> onSaved()
            is CompleteResult.Invalid -> issues = r.issues
        }
    }

    fun isEmptyDraft() = lines.value.isEmpty() && reason.isBlank() && receipt.value?.departmentId == null
    fun discard(onDone: () -> Unit) = viewModelScope.launch { repo.deleteDraft(localId); onDone() }
}

@Composable
private fun FieldError(issue: Issue?) {
    if (issue != null) Text(errorText(issue.code, issue.params), color = SanovaColors.Error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun containerText(l: ReceiptLineEntity, existingCode: String?): String = when (l.containerKind) {
    ContainerKind.ORIGINAL.name -> stringResource(R.string.return_container_original_short, l.boxCode)
    ContainerKind.EXISTING.name -> stringResource(R.string.return_container_existing_short, existingCode ?: "—")
    ContainerKind.NEW.name -> stringResource(R.string.return_container_new_short, l.newBoxCode ?: "—") + " · " + stringResource(R.string.pack_size_option, l.packSize)
    else -> "—"
}

/** "T006 / Tầng 1" như mockup. */
private fun LocationEntity.label() = "$shelfCode / $tierName"

/**
 * Thẻ dòng hoàn (M089/M090): icon thùng, mã + sản phẩm, badge tình trạng hàng; vị trí nhận; "Hoàn một phần"/"Nguyên box" và PCS.
 * Nhấn giữ để xóa dòng khi còn ở form.
 */
@Composable
private fun ReturnLineCard(l: ReceiptLineEntity, vm: ReturnViewModel, condition: String, onLongClick: (() -> Unit)? = null) {
    val existing = l.containerBoxId?.let { vm.projection.value?.boxes?.get(it)?.box?.boxCode }
    val loc = vm.locations.value.firstOrNull { it.id == l.destLocationId }
    SanovaCard(onLongClick = onLongClick, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.md, bottom = Spacing.lg)) {
        Row(verticalAlignment = Alignment.Top) {
            ScentBoxIcon(l.productCode, Modifier.padding(top = Spacing.xs))
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(l.boxCode, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Text(l.productCode, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
            }
            Pill(condition)
        }
        Spacer(Modifier.height(10.dp))
        Text(loc?.label() ?: l.destLocationCode ?: "—", style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
        if (l.containerKind != ContainerKind.ORIGINAL.name) {
            Text(containerText(l, existing), style = MaterialTheme.typography.bodySmall, color = SanovaColors.OnSurfaceVariant)
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (l.returnMode == ReturnMode.FULL_BOX.name) R.string.return_mode_full else R.string.return_mode_partial),
                style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface, modifier = Modifier.weight(1f))
            Text(if (l.actualPcs > 0) pcsText(l.actualPcs) else "—", style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
        }
        l.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SanovaColors.Error) }
    }
}

/** Nhãn tình trạng hàng (mockup "Tình trạng hàng"): xác nhận đủ điều kiện lên kệ là điều kiện bắt buộc của phiếu hoàn. */
@Composable
private fun conditionLabel(confirmed: Boolean) = stringResource(if (confirmed) R.string.return_condition_ok else R.string.return_condition_pending)

/**
 * M084 (Hàng lẻ) / M085 (Nguyên box) / M096 (lỗi): Người lập; Mã box tham chiếu (tự tìm dòng xuất khi đủ mã); chip hình thức hoàn;
 * Sản phẩm, Quy cách gốc, Số box nguyên | PCS lẻ thực trả; thùng nhận; Kệ nhận | Tầng nhận; Bộ phận trả; Tình trạng hàng; Lý do hoàn.
 */
@Composable
fun ReturnFormScreen(nav: NavController, vm: ReturnViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    val online by vm.isOnline.collectAsState()
    val cursor by vm.cursor.collectAsState()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var shelfPick by rememberSaveable { mutableStateOf<String?>(null) }
    ScanResultEffect(nav) { hits -> vm.onCodeScanned(hits) }
    // Khôi phục nháp + bật lưu tự động dòng hoàn (một lần cho màn này).
    LaunchedEffect(Unit) { vm.attachForm() }
    val back: () -> Unit = { if (vm.isEmptyDraft()) vm.discard { nav.popBackStack() } else leaving = true }
    BackHandler(onBack = back)
    val receipt = r ?: return
    val headerOk = receipt.departmentId != null && vm.reason.isNotBlank() && receipt.eligibilityConfirmed
    val c = vm.chosen
    // Lỗi chỉ hiện sau khi bấm "Đối chiếu", nhưng luôn tính theo dữ liệu hiện tại: sửa xong là hết lỗi.
    val e = if (submitted) vm.lineIssues() else emptyMap()
    ScreenScaffold(stringResource(R.string.uc_return), onBack = back, bottomBar = {
        BottomActions(stringResource(R.string.common_review), {
            submitted = true
            val lineOk = if (vm.chosen != null) vm.lineIssues().isEmpty() else lines.isNotEmpty()
            if (headerOk && lineOk) vm.flush { nav.navigate(Routes.returnReview(vm.localId)) }
        }, primaryEnabled = vm.chosen != null || lines.isNotEmpty(), secondaryText = stringResource(R.string.common_save_draft),
            onSecondary = { vm.flush { nav.navigate(Routes.draftSaved(vm.localId)) { popUpTo(Routes.HOME) } } })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            item {
                Text(stringResource(R.string.receipt_creator_readonly, vm.creator), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                if (c != null) {
                    val fullBlock = vm.fullBoxBlocker(c)
                    Spacer(Modifier.height(Spacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        SanovaChip(stringResource(R.string.return_mode_loose), vm.mode == ReturnMode.LOOSE, { vm.chooseMode(ReturnMode.LOOSE) }, Modifier.weight(1f))
                        SanovaChip(stringResource(R.string.return_mode_full), vm.mode == ReturnMode.FULL_BOX,
                            { if (fullBlock == null) vm.chooseMode(ReturnMode.FULL_BOX) }, Modifier.weight(1f))
                    }
                    fullBlock?.let { if (vm.mode == ReturnMode.FULL_BOX) Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.Error) }
                    FieldError(e["mode"])
                }
            }
            if (c != null) item {
                TextInput(stringResource(R.string.field_product), c.productCode.ifEmpty { "—" }, {}, required = true, readOnly = true)
            }
            item {
                TextInput(stringResource(R.string.field_box_code_return), vm.codeInput, { vm.onCodeInput(it) }, required = true,
                    error = vm.searchError?.let { errorText(it) } ?: if (submitted && lines.isEmpty() && c == null) stringResource(R.string.return_err_box) else null,
                    trailingPadding = 0.dp,
                    trailing = {
                        IconButton(onClick = { nav.navigate(Routes.scan(ScanPurpose.RETURN_BOX.name)) }, modifier = Modifier.size(48.dp)) {
                            Icon(SanovaIcons.QrScan, contentDescription = stringResource(R.string.cd_scan_box), tint = SanovaColors.OnSurface)
                        }
                    })
            }
            if (vm.searching) item { LoadingBlock(stringResource(R.string.return_searching)) }
            vm.candidates?.let { list ->
                if (vm.fromCache) item { Banner(BannerKind.OFFLINE, stringResource(R.string.return_from_cache_title), stringResource(R.string.return_from_cache_message)) }
                if (list.isEmpty()) item { Banner(BannerKind.WARNING, stringResource(R.string.return_no_issue_lines), stringResource(R.string.return_no_issue_lines_hint)) }
                // Nhiều dòng xuất cùng mã box: chọn dòng cần hoàn.
                if (list.count { it.remainingPcs > 0 } > 1 || (list.isNotEmpty() && list.none { it.remainingPcs > 0 })) {
                    items(list.size, key = { list[it].issueLineId }) { i ->
                        val cand = list[i]
                        val ok = cand.remainingPcs > 0
                        SanovaCard(onClick = if (ok) ({ vm.choose(cand) }) else null, selected = c?.issueLineId == cand.issueLineId,
                            containerColor = if (ok) SanovaColors.Surface else SanovaColors.NeutralContainer) {
                            Text(stringResource(R.string.return_issue_line_title, cand.receiptNumber, Fmt.date(cand.issueDate)), style = MaterialTheme.typography.titleMedium,
                                color = SanovaColors.OnSurface)
                            KeyValue(stringResource(R.string.field_department_receive), cand.departmentName ?: "—")
                            KeyValue(stringResource(R.string.return_issued), pcsText(cand.issuedPcs))
                            KeyValue(stringResource(R.string.return_remaining), pcsText(cand.remainingPcs))
                        }
                    }
                }
            }
            if (c != null) {
                item { TextInput(stringResource(R.string.return_pack_original), stringResource(R.string.unit_pcs_number, c.packSize), {}, readOnly = true) }
                item {
                    val full = vm.mode == ReturnMode.FULL_BOX
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        TextInput(stringResource(R.string.return_full_boxes), if (full) "1" else "0", {}, Modifier.weight(1f), required = full, readOnly = true)
                        NumberInput(stringResource(R.string.return_loose_pcs), if (full) "0" else vm.pcsInput, { vm.pcsInput = it }, Modifier.weight(1f),
                            required = !full, enabled = !full, error = e["pcs"]?.let { errorText(it.code, it.params) })
                    }
                }
                item {
                    val loose = vm.mode == ReturnMode.LOOSE
                    val kinds = buildList {
                        add(ContainerKind.ORIGINAL to stringResource(R.string.return_container_original))
                        if (loose) {
                            if (vm.existingOptions(c).isNotEmpty()) add(ContainerKind.EXISTING to stringResource(R.string.return_container_existing))
                            add(ContainerKind.NEW to stringResource(R.string.return_container_new))
                        }
                    }
                    SelectorField(stringResource(R.string.return_container_title), kinds.firstOrNull { it.first == vm.kind }?.second, { picker = "kind" }, required = true,
                        error = e["container"]?.let { errorText(it.code, it.params) } ?: vm.originalBlocker(c)?.takeIf { vm.kind == ContainerKind.ORIGINAL }?.let { stringResource(it) })
                }
                when (vm.kind) {
                    ContainerKind.EXISTING -> item {
                        val pb = vm.containerBoxId?.let { vm.projection.value?.boxes?.get(it) }
                        SelectorField(stringResource(R.string.return_pick_container), pb?.box?.boxCode, { picker = "container" }, required = true)
                    }
                    ContainerKind.NEW -> {
                        item {
                            TextInput(stringResource(R.string.field_new_box_code), vm.newCodeInput, { vm.newCodeInput = it.uppercase().take(16) }, required = true,
                                error = e["newCode"]?.let { errorText(it.code, it.params) })
                        }
                        // Thùng mới có thể khác quy cách thùng gốc: chọn 48 / 50 PCS/box hoặc gõ số khác.
                        item {
                            PackSizeField(stringResource(R.string.return_pack_new), vm.newPackInput, { vm.newPackInput = it }, required = true,
                                error = e["pack"]?.let { stringResource(R.string.err_pack_size) })
                        }
                    }
                    else -> {}
                }
                if (vm.kind == ContainerKind.ORIGINAL || vm.kind == ContainerKind.NEW) item {
                    val dest = vm.locations.value.firstOrNull { it.id == vm.destinationId }
                    val shelf = shelfPick ?: dest?.shelfCode
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        SelectorField(stringResource(R.string.return_shelf), shelf, { picker = "shelf" }, Modifier.weight(1f), required = true,
                            error = e["destination"]?.takeIf { dest == null }?.let { errorText(it.code, it.params) })
                        SelectorField(stringResource(R.string.return_tier), dest?.takeIf { it.shelfCode == shelf }?.let { Regex("\\d+").find(it.tierName)?.value ?: it.tierName },
                            { picker = "destination" }, Modifier.weight(1f), required = true, enabled = shelf != null,
                            error = e["destination"]?.takeIf { dest != null }?.let { errorText(it.code, it.params) })
                    }
                }
            }
            // "Thông tin box": dòng hoàn của form, cập nhật ngay khi người dùng nhập (không còn nút "Thêm dòng hoàn").
            // Nháp cũ có nhiều dòng: các dòng còn lại hiện bên dưới, nhấn giữ để xóa.
            val own = vm.previewLine()
            val others = lines.filter { own == null || it.lineId != own.lineId }
            if (own != null || others.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.return_box_info)) }
                if (own != null) item(key = "own-line") { ReturnLineCard(own, vm, conditionLabel(receipt.eligibilityConfirmed)) }
                items(others.size, key = { others[it].lineId }) { i ->
                    ReturnLineCard(others[i], vm, conditionLabel(receipt.eligibilityConfirmed)) { deleting = others[i].lineId }
                }
            }
            item {
                SelectorField(stringResource(R.string.field_department_return), departments.firstOrNull { it.id == receipt.departmentId }?.name,
                    { picker = "department" }, required = true,
                    error = if (submitted && receipt.departmentId == null) stringResource(R.string.err_department_required) else null)
            }
            item {
                SelectorField(stringResource(R.string.return_condition), if (submitted || receipt.eligibilityConfirmed) conditionLabel(receipt.eligibilityConfirmed) else null,
                    { picker = "condition" }, required = true,
                    error = if (submitted && !receipt.eligibilityConfirmed) stringResource(R.string.err_quality_confirmation) else null)
            }
            item {
                TextInput(stringResource(R.string.field_reason_return), vm.reason, { vm.onReason(it) }, required = true, singleLine = false, minLines = 3,
                    error = if (submitted && vm.reason.isBlank()) stringResource(R.string.err_reason_required) else null)
            }
        }
    }
    when (picker) {
        "department" -> SelectorSheet(stringResource(R.string.field_department_return), departments.map { SelectorOption(it.id, it.name, it.code) },
            receipt.departmentId, { o -> vm.setDepartment(o.id); picker = null }, { picker = null })
        "condition" -> SelectorSheet(stringResource(R.string.return_condition), listOf(
            SelectorOption("ok", stringResource(R.string.return_condition_ok)), SelectorOption("pending", stringResource(R.string.return_condition_pending))),
            if (receipt.eligibilityConfirmed) "ok" else null, { o -> vm.setEligibility(o.id == "ok"); picker = null }, { picker = null }, searchable = false)
        "kind" -> if (c != null) {
            val loose = vm.mode == ReturnMode.LOOSE
            SelectorSheet(stringResource(R.string.return_container_title), buildList {
                add(SelectorOption(ContainerKind.ORIGINAL.name, stringResource(R.string.return_container_original), enabled = vm.originalBlocker(c) == null,
                    reason = vm.originalBlocker(c)?.let { stringResource(it) }))
                if (loose) {
                    add(SelectorOption(ContainerKind.EXISTING.name, stringResource(R.string.return_container_existing), enabled = vm.existingOptions(c).isNotEmpty(),
                        reason = if (vm.existingOptions(c).isEmpty()) stringResource(R.string.return_container_existing_none) else null))
                    add(SelectorOption(ContainerKind.NEW.name, stringResource(R.string.return_container_new)))
                }
            }, vm.kind?.name, { o -> vm.chooseKind(ContainerKind.valueOf(o.id)); picker = null }, { picker = null }, searchable = false)
        }
        "container" -> if (c != null) SelectorSheet(stringResource(R.string.return_pick_container), vm.existingOptions(c).map { pb ->
            val room = vm.roomIn(pb)
            SelectorOption(pb.box.id, pb.box.boxCode, stringResource(R.string.return_container_room, pb.box.onShelfPcs, pb.box.packSize,
                vm.locations.value.firstOrNull { it.id == pb.box.locationId }?.label() ?: "—"),
                enabled = room >= vm.pcs().coerceAtLeast(1), reason = if (room < vm.pcs().coerceAtLeast(1)) stringResource(R.string.return_container_no_room, room) else null)
        }, vm.containerBoxId, { o -> vm.containerBoxId = o.id; picker = null }, { picker = null }, searchable = true)
        "shelf" -> if (c != null) {
            val shelves = vm.destinationOptions(c).map { it.location.shelfCode }.distinct().sorted()
            SelectorSheet(stringResource(R.string.return_shelf), shelves.map { SelectorOption(it, it) }, shelfPick,
                { o -> shelfPick = o.id; if (vm.locations.value.firstOrNull { it.id == vm.destinationId }?.shelfCode != o.id) vm.destinationId = null; picker = null },
                { picker = null }, searchable = true)
        }
        "destination" -> if (c != null) {
            val shelf = shelfPick ?: vm.locations.value.firstOrNull { it.id == vm.destinationId }?.shelfCode
            SelectorSheet(stringResource(R.string.return_tier), vm.destinationOptions(c).filter { it.location.shelfCode == shelf }.map { d ->
                SelectorOption(d.location.id, d.location.tierName, stringResource(R.string.location_free_slots, d.free.coerceAtLeast(0)), enabled = d.reason == null,
                    reason = d.reason?.let { stringResource(it) })
            }, vm.destinationId, { o -> vm.destinationId = o.id; picker = null }, { picker = null }, searchable = false)
        }
    }
    deleting?.let { id ->
        ConfirmDialog(stringResource(R.string.return_delete_line_title), stringResource(R.string.return_delete_line_message), stringResource(R.string.common_delete),
            onConfirm = { vm.removeLine(id); deleting = null }, onDismiss = { deleting = null }, destructive = true)
    }
    if (leaving) UnsavedChangesDialog(onKeepEditing = { leaving = false },
        onSaveDraft = { leaving = false; vm.flush { nav.navigate(Routes.draftSaved(vm.localId)) { popUpTo(Routes.HOME) } } },
        onDiscard = { leaving = false; vm.discard { nav.popBackStack() } })
}

/** M089/M090: thẻ Bộ phận trả / Người lập / Ngày nhận lại / Vị trí nhận / Tổng thực trả; thẻ dòng hoàn; thẻ Phiếu xuất liên quan / Lý do hoàn. */
@Composable
fun ReturnReviewScreen(nav: NavController, vm: ReturnViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    val locations by vm.locations.collectAsState()
    var saving by rememberSaveable { mutableStateOf(false) }
    val receipt = r ?: return
    ScreenScaffold(stringResource(R.string.return_review_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.return_save), {
            saving = true
            vm.complete { nav.navigate(Routes.saved(vm.localId)) { popUpTo(Routes.HOME) } }.invokeOnCompletion { saving = false }
        }, loading = saving, secondaryText = stringResource(R.string.common_edit_info), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            if (vm.issues.isNotEmpty()) item {
                Banner(BannerKind.ERROR, stringResource(R.string.review_fix_title), vm.issues.map { "• " + issueText(it, lines) }.joinToString("\n"))
            }
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.field_department_return), departments.firstOrNull { it.id == receipt.departmentId }?.name ?: "—")
                    KeyValue(stringResource(R.string.receipt_field_creator), vm.creator)
                    KeyValue(stringResource(R.string.field_return_date), Fmt.date(receipt.businessDate))
                    KeyValue(stringResource(R.string.inbound_field_location), lines.mapNotNull { l -> locations.firstOrNull { it.id == l.destLocationId }?.label() ?: l.destLocationCode }
                        .distinct().joinToString(", ").ifEmpty { "—" })
                    KeyValue(stringResource(R.string.return_total), pcsText(lines.sumOf { it.actualPcs }))
                }
            }
            items(lines.size, key = { lines[it].lineId }) { i -> ReturnLineCard(lines[i], vm, conditionLabel(receipt.eligibilityConfirmed)) }
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.return_related_issue), lines.mapNotNull { vm.issueRef(it.originalIssueLineId) }.distinct().joinToString(", ").ifEmpty { "—" })
                    KeyValue(stringResource(R.string.field_reason_return), receipt.reason.ifBlank { "—" })
                }
            }
        }
    }
}
