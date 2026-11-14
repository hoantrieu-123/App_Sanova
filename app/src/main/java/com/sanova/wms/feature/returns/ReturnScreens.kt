@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.sanova.wms.feature.returns

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NumberInput
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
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
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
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
    var destinationId by mutableStateOf<String?>(null)
    var lineNote by mutableStateOf("")
    var lineErrors by mutableStateOf<Map<String, Issue>>(emptyMap())
        private set
    var issues by mutableStateOf<List<Issue>>(emptyList())
        private set
    private val issueRefs = mutableMapOf<String, String>()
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
        hits.firstOrNull()?.let { codeInput = it.code; search() }
    }

    fun search() = viewModelScope.launch {
        searchError = null; candidates = null; chosen = null; resetLine()
        val code = BoxCode.parseOrNull(codeInput)?.value
        if (code == null) { searchError = ErrorCodes.INVALID_BOX_CODE; return@launch }
        codeInput = code
        searching = true
        val proj = projection.value
        val draft = repo.linesNow(localId)
        fun pending(id: String) = (proj?.pendingReturned?.get(id) ?: 0) + draft.filter { it.originalIssueLineId == id }.sumOf { it.actualPcs }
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
        candidates?.filter { it.remainingPcs > 0 }?.singleOrNull()?.let { choose(it) }
    }

    fun choose(c: ReturnCandidate) {
        chosen = c
        resetLine()
        // Mặc định bộ phận hoàn = bộ phận đã nhận ở dòng xuất gốc; người dùng vẫn đổi được.
        if (receipt.value?.departmentId == null && c.departmentId != null) setDepartment(c.departmentId)
    }

    private fun resetLine() {
        mode = null; pcsInput = ""; kind = null; containerBoxId = null; newCodeInput = ""; destinationId = null; lineNote = ""; lineErrors = emptyMap()
    }

    fun originalBox(c: ReturnCandidate): ProjectedBox? = projection.value?.boxes?.get(c.boxId)

    /** null = dùng được thùng gốc; khác null = lý do (string res). */
    fun originalBlocker(c: ReturnCandidate): Int? = when {
        originalBox(c)?.onShelf == true -> R.string.return_original_on_shelf
        lines.value.any { it.containerKind == ContainerKind.ORIGINAL.name && it.sourceBoxId == c.boxId } -> R.string.return_original_used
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
    }

    fun pcs(): Int = pcsInput.toIntOrNull() ?: 0

    private fun addingInto(boxId: String): Int =
        lines.value.filter { it.containerKind == ContainerKind.EXISTING.name && it.containerBoxId == boxId }.sumOf { it.actualPcs }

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
        val draftSlots = lines.value.filter { it.containerKind != ContainerKind.EXISTING.name }.groupingBy { it.destLocationId }.eachCount()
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

    fun addLine() = viewModelScope.launch {
        val c = chosen ?: return@launch
        val errs = mutableMapOf<String, Issue>()
        val m = mode
        val k = kind
        val pcs = pcs()
        if (m == null) errs["mode"] = Issue("RETURN_MODE_REQUIRED", "mode")
        if (pcs <= 0) errs["pcs"] = Issue(ErrorCodes.INVALID_QUANTITY, "pcs")
        else if (pcs > c.remainingPcs) errs["pcs"] = Issue(ErrorCodes.RETURN_EXCEEDS_ISSUED, "pcs", params = mapOf("remainingPcs" to "${c.remainingPcs}"))
        var dest: LocationEntity? = null
        var containerId: String? = null
        var newCode: String? = null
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
                    containerId = pb.box.id
                    dest = locations.value.firstOrNull { it.id == pb.box.locationId }
                    if (dest == null) errs["container"] = Issue("LOCATION_REQUIRED", "container")
                }
            }
            ContainerKind.NEW -> {
                val parsed = BoxCode.parseOrNull(newCodeInput)
                when {
                    parsed == null -> errs["newCode"] = Issue(ErrorCodes.INVALID_BOX_CODE, "newCode")
                    product != null && parsed.prefix != product.boxPrefix ->
                        errs["newCode"] = Issue(ErrorCodes.BOX_PREFIX_MISMATCH, "newCode", params = mapOf("code" to parsed.value, "prefix" to product.boxPrefix))
                    projection.value?.byCode(parsed.value) != null || lines.value.any { it.newBoxCode == parsed.value } ->
                        errs["newCode"] = Issue(ErrorCodes.BOX_CODE_EXISTS, "newCode", params = mapOf("code" to parsed.value))
                    else -> newCode = parsed.value
                }
                if (pcs > c.packSize) errs["pcs"] = Issue(ErrorCodes.CONTAINER_OVERFLOW, "pcs")
                containerId = UUID.randomUUID().toString()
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
                else -> dest = opt.location
            }
        }
        if (m == ReturnMode.FULL_BOX && (fullBoxBlocker(c) != null || pcs != c.issuedPcs || k != ContainerKind.ORIGINAL)) {
            errs["mode"] = Issue("FULL_BOX_NOT_AVAILABLE", "mode")
        }
        lineErrors = errs
        val d = dest
        if (errs.isNotEmpty() || m == null || k == null || d == null) return@launch
        val src = originalBox(c)?.box
        repo.addReturnLine(localId, ReceiptLineEntity(
            lineId = UUID.randomUUID().toString(), receiptLocalId = localId, groupId = null, lineNo = 0, productId = c.productId,
            productCode = c.productCode, boxId = null, boxCode = c.boxCode, batchId = src?.batchId, receivedDate = src?.receivedDate,
            externalBatchCode = src?.externalBatchCode, shelvedDate = null, sourceLocationId = null, sourceLocationCode = null,
            destLocationId = d.id, destLocationCode = d.code, packSize = c.packSize, actualPcs = pcs, returnMode = m.name,
            originalIssueLineId = c.issueLineId, sourceBoxId = c.boxId, containerKind = k.name, containerBoxId = containerId, newBoxCode = newCode,
            boxVersion = null, afterOperationId = null, note = lineNote.trim().ifEmpty { null }, errorCode = null, errorMessage = null,
        ))
        candidates = null; chosen = null; codeInput = ""; resetLine()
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
private fun ChoiceCard(title: String, subtitle: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    SanovaCard(onClick = if (enabled) onClick else null, selected = selected) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun FieldError(issue: Issue?) {
    if (issue != null) Text(errorText(issue.code, issue.params), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun containerText(l: ReceiptLineEntity, existingCode: String?): String = when (l.containerKind) {
    ContainerKind.ORIGINAL.name -> stringResource(R.string.return_container_original_short, l.boxCode)
    ContainerKind.EXISTING.name -> stringResource(R.string.return_container_existing_short, existingCode ?: "—")
    ContainerKind.NEW.name -> stringResource(R.string.return_container_new_short, l.newBoxCode ?: "—")
    else -> "—"
}

@Composable
private fun ReturnLineCard(l: ReceiptLineEntity, vm: ReturnViewModel, onDelete: (() -> Unit)?) {
    val existing = l.containerBoxId?.let { vm.projection.value?.boxes?.get(it)?.box?.boxCode }
    SanovaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScentBoxIcon(l.productCode)
            Column(Modifier.weight(1f).padding(start = Spacing.md)) {
                Text("${l.boxCode} · ${l.productCode}", style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (l.returnMode == ReturnMode.FULL_BOX.name) R.string.return_mode_full else R.string.return_mode_loose) +
                    " · " + containerText(l, existing), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.return_to_location, l.destLocationCode ?: "—"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                vm.issueRef(l.originalIssueLineId)?.let {
                    Text(stringResource(R.string.return_from_issue, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                l.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(pcsText(l.actualPcs), style = MaterialTheme.typography.titleSmall)
                if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.common_delete)) }
            }
        }
    }
}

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
    ScanResultEffect(nav) { vm.onCodeScanned(it) }
    val back: () -> Unit = { if (vm.isEmptyDraft()) vm.discard { nav.popBackStack() } else leaving = true }
    BackHandler(onBack = back)
    val receipt = r ?: return
    val headerOk = receipt.departmentId != null && vm.reason.isNotBlank() && receipt.eligibilityConfirmed
    ScreenScaffold(stringResource(R.string.uc_return), onBack = back, bottomBar = {
        BottomActions(stringResource(R.string.common_review), {
            submitted = true
            if (headerOk && lines.isNotEmpty()) vm.flush { nav.navigate(Routes.returnReview(vm.localId)) }
        }, primaryEnabled = lines.isNotEmpty(), secondaryText = stringResource(R.string.common_save_draft),
            onSecondary = { vm.flush { nav.popBackStack(Routes.HOME, false) } },
            hint = when {
                lines.isEmpty() -> stringResource(R.string.return_add_line_hint)
                submitted && !headerOk -> stringResource(R.string.return_header_incomplete)
                else -> null
            })
    }) { padding ->
        PageColumn(padding) {
            if (!online) item { OfflineBanner(savedAt = cursor?.lastSuccessAt) }
            item {
                Text(stringResource(R.string.receipt_creator_readonly, vm.creator), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                SelectorField(stringResource(R.string.field_department_return), departments.firstOrNull { it.id == receipt.departmentId }?.name,
                    { picker = "department" }, required = true,
                    error = if (submitted && receipt.departmentId == null) stringResource(R.string.err_department_required) else null)
            }
            item { DateInput(stringResource(R.string.field_return_date), LocalDate.parse(receipt.businessDate), { vm.setDate(it) }, required = true, maxDate = vm.today) }
            item {
                TextInput(stringResource(R.string.field_reason_return), vm.reason, { vm.onReason(it) }, required = true, singleLine = false,
                    error = if (submitted && vm.reason.isBlank()) stringResource(R.string.err_reason_required) else null)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(R.string.reason_return_excess, R.string.reason_return_packing_done).forEach { id ->
                        val t = stringResource(id)
                        AssistChip(onClick = { vm.onReason(t) }, label = { Text(t) })
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(receipt.eligibilityConfirmed, role = Role.Checkbox, onValueChange = { vm.setEligibility(it) }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = receipt.eligibilityConfirmed, onCheckedChange = null)
                    Text(stringResource(R.string.return_eligibility_confirm), style = MaterialTheme.typography.bodyLarge)
                }
                if (submitted && !receipt.eligibilityConfirmed) Text(stringResource(R.string.err_quality_confirmation), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (lines.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.return_lines_added, lines.size)) }
                items(lines.size, key = { lines[it].lineId }) { i -> ReturnLineCard(lines[i], vm) { deleting = lines[i].lineId } }
            }
            item { SectionTitle(stringResource(R.string.return_add_line_title)) }
            item {
                TextInput(stringResource(R.string.field_box_code_return), vm.codeInput, { vm.codeInput = it.uppercase().take(16) },
                    supporting = stringResource(R.string.return_box_code_hint),
                    error = vm.searchError?.let { errorText(it) },
                    trailing = {
                        IconButton(onClick = { nav.navigate(Routes.scan(ScanPurpose.RETURN_BOX.name)) }) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = stringResource(R.string.cd_scan_box))
                        }
                    })
                OutlinedButton(onClick = { vm.search() }, enabled = vm.codeInput.isNotBlank() && !vm.searching,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.return_find_issue_lines)) }
            }
            if (vm.searching) item { LoadingBlock(stringResource(R.string.return_searching)) }
            vm.candidates?.let { list ->
                if (vm.fromCache) item {
                    Banner(BannerKind.OFFLINE, stringResource(R.string.return_from_cache_title), stringResource(R.string.return_from_cache_message))
                }
                if (list.isEmpty()) item { Banner(BannerKind.WARNING, stringResource(R.string.return_no_issue_lines), stringResource(R.string.return_no_issue_lines_hint)) }
                items(list.size, key = { list[it].issueLineId }) { i ->
                    val c = list[i]
                    val ok = c.remainingPcs > 0
                    SanovaCard(onClick = if (ok) ({ vm.choose(c) }) else null, selected = vm.chosen?.issueLineId == c.issueLineId) {
                        Text(stringResource(R.string.return_issue_line_title, c.receiptNumber, Fmt.date(c.issueDate)), style = MaterialTheme.typography.titleMedium)
                        KeyValue(stringResource(R.string.field_product), c.productCode.ifEmpty { "—" })
                        KeyValue(stringResource(R.string.field_department_receive), c.departmentName ?: "—")
                        KeyValue(stringResource(R.string.return_issued), pcsText(c.issuedPcs))
                        KeyValue(stringResource(R.string.return_returned), pcsText(c.returnedPcs))
                        if (c.pendingPcs > 0) KeyValue(stringResource(R.string.return_pending_on_device), pcsText(c.pendingPcs))
                        KeyValue(stringResource(R.string.return_remaining), pcsText(c.remainingPcs), emphasis = true)
                        if (!ok) Text(stringResource(R.string.return_nothing_left), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            vm.chosen?.let { c -> item { LineEditor(vm, c, onPickContainer = { picker = "container" }, onPickDestination = { picker = "destination" }) } }
        }
    }
    val c = vm.chosen
    when (picker) {
        "department" -> SelectorSheet(stringResource(R.string.field_department_return), departments.map { SelectorOption(it.id, it.name, it.code) },
            receipt.departmentId, { o -> vm.setDepartment(o.id); picker = null }, { picker = null })
        "container" -> if (c != null) SelectorSheet(stringResource(R.string.return_pick_container), vm.existingOptions(c).map { pb ->
            val room = vm.roomIn(pb)
            SelectorOption(pb.box.id, pb.box.boxCode, stringResource(R.string.return_container_room, pb.box.onShelfPcs, pb.box.packSize,
                vm.locations.value.firstOrNull { it.id == pb.box.locationId }?.code ?: "—"),
                enabled = room >= vm.pcs().coerceAtLeast(1), reason = if (room < vm.pcs().coerceAtLeast(1)) stringResource(R.string.return_container_no_room, room) else null)
        }, vm.containerBoxId, { o -> vm.containerBoxId = o.id; picker = null }, { picker = null }, searchable = true)
        "destination" -> if (c != null) SelectorSheet(stringResource(R.string.field_destination_location), vm.destinationOptions(c).map { d ->
            SelectorOption(d.location.id, d.location.code, stringResource(R.string.location_free_slots, d.free.coerceAtLeast(0)), enabled = d.reason == null,
                reason = d.reason?.let { stringResource(it) })
        }, vm.destinationId, { o -> vm.destinationId = o.id; picker = null }, { picker = null }, searchable = true)
    }
    deleting?.let { id ->
        ConfirmDialog(stringResource(R.string.return_delete_line_title), stringResource(R.string.return_delete_line_message), stringResource(R.string.common_delete),
            onConfirm = { vm.removeLine(id); deleting = null }, onDismiss = { deleting = null }, destructive = true)
    }
    if (leaving) UnsavedChangesDialog(onKeepEditing = { leaving = false },
        onSaveDraft = { leaving = false; vm.flush { nav.popBackStack() } },
        onDiscard = { leaving = false; vm.discard { nav.popBackStack() } })
}

@Composable
private fun LineEditor(vm: ReturnViewModel, c: ReturnCandidate, onPickContainer: () -> Unit, onPickDestination: () -> Unit) {
    val e = vm.lineErrors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.return_mode_title))
        val fullBlock = vm.fullBoxBlocker(c)
        ChoiceCard(stringResource(R.string.return_mode_full), fullBlock?.let { stringResource(it) } ?: stringResource(R.string.return_mode_full_hint, c.issuedPcs),
            vm.mode == ReturnMode.FULL_BOX, fullBlock == null) { vm.chooseMode(ReturnMode.FULL_BOX) }
        ChoiceCard(stringResource(R.string.return_mode_loose), stringResource(R.string.return_mode_loose_hint, c.remainingPcs),
            vm.mode == ReturnMode.LOOSE, true) { vm.chooseMode(ReturnMode.LOOSE) }
        FieldError(e["mode"])
        if (vm.mode != null) {
            NumberInput(stringResource(R.string.field_return_pcs), vm.pcsInput, { vm.pcsInput = it }, required = true,
                enabled = vm.mode == ReturnMode.LOOSE, supporting = stringResource(R.string.return_pcs_hint, c.remainingPcs, c.packSize),
                error = e["pcs"]?.let { errorText(it.code, it.params) })
            SectionTitle(stringResource(R.string.return_container_title))
            val origBlock = vm.originalBlocker(c)
            ChoiceCard(stringResource(R.string.return_container_original), origBlock?.let { stringResource(it) } ?: stringResource(R.string.return_container_original_hint, c.boxCode),
                vm.kind == ContainerKind.ORIGINAL, origBlock == null) { vm.chooseKind(ContainerKind.ORIGINAL) }
            if (vm.mode == ReturnMode.LOOSE) {
                val existing = vm.existingOptions(c)
                ChoiceCard(stringResource(R.string.return_container_existing),
                    if (existing.isEmpty()) stringResource(R.string.return_container_existing_none) else stringResource(R.string.return_container_existing_hint),
                    vm.kind == ContainerKind.EXISTING, existing.isNotEmpty()) { vm.chooseKind(ContainerKind.EXISTING) }
                ChoiceCard(stringResource(R.string.return_container_new), stringResource(R.string.return_container_new_hint),
                    vm.kind == ContainerKind.NEW, true) { vm.chooseKind(ContainerKind.NEW) }
            }
            FieldError(e["container"])
            when (vm.kind) {
                ContainerKind.EXISTING -> {
                    val pb = vm.containerBoxId?.let { vm.projection.value?.boxes?.get(it) }
                    SelectorField(stringResource(R.string.return_pick_container), pb?.box?.boxCode, onPickContainer, required = true,
                        supporting = pb?.let { stringResource(R.string.return_existing_location, vm.locations.value.firstOrNull { l -> l.id == it.box.locationId }?.code ?: "—") })
                }
                ContainerKind.NEW -> TextInput(stringResource(R.string.field_new_box_code), vm.newCodeInput, { vm.newCodeInput = it.uppercase().take(16) }, required = true,
                    supporting = stringResource(R.string.return_new_code_hint, vm.products.value.firstOrNull { it.id == c.productId }?.boxPrefix ?: ""),
                    error = e["newCode"]?.let { errorText(it.code, it.params) })
                else -> {}
            }
            if (vm.kind == ContainerKind.ORIGINAL || vm.kind == ContainerKind.NEW) {
                SelectorField(stringResource(R.string.field_destination_location), vm.locations.value.firstOrNull { it.id == vm.destinationId }?.code,
                    onPickDestination, required = true, error = e["destination"]?.let { errorText(it.code, it.params) })
            }
            TextInput(stringResource(R.string.field_line_note), vm.lineNote, { vm.lineNote = it.take(500) }, singleLine = false)
            Button(onClick = { vm.addLine() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.return_add_line)) }
        }
    }
}

@Composable
fun ReturnReviewScreen(nav: NavController, vm: ReturnViewModel = hiltViewModel()) {
    val r by vm.receipt.collectAsState()
    val lines by vm.lines.collectAsState()
    val departments by vm.departments.collectAsState()
    var saving by rememberSaveable { mutableStateOf(false) }
    val receipt = r ?: return
    ScreenScaffold(stringResource(R.string.return_review_title), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.return_save), {
            saving = true
            vm.complete { nav.navigate(Routes.saved(vm.localId)) { popUpTo(Routes.HOME) } }.invokeOnCompletion { saving = false }
        }, loading = saving, secondaryText = stringResource(R.string.common_edit), onSecondary = { nav.popBackStack() })
    }) { padding ->
        PageColumn(padding) {
            if (vm.issues.isNotEmpty()) item {
                Banner(BannerKind.ERROR, stringResource(R.string.review_fix_title), vm.issues.map { "• " + issueText(it, lines) }.joinToString("\n"))
            }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.field_department_return), departments.firstOrNull { it.id == receipt.departmentId }?.name ?: "—")
                    KeyValue(stringResource(R.string.receipt_field_creator), vm.creator)
                    KeyValue(stringResource(R.string.field_return_date), Fmt.date(receipt.businessDate))
                    KeyValue(stringResource(R.string.receipt_field_reason), receipt.reason.ifBlank { "—" })
                    KeyValue(stringResource(R.string.return_eligibility_short),
                        stringResource(if (receipt.eligibilityConfirmed) R.string.common_confirmed else R.string.common_not_confirmed))
                    KeyValue(stringResource(R.string.receipt_field_total), pcsText(lines.sumOf { it.actualPcs }), emphasis = true)
                }
            }
            item { SectionTitle(stringResource(R.string.return_lines_added, lines.size)) }
            items(lines.size, key = { lines[it].lineId }) { i -> ReturnLineCard(lines[i], vm, null) }
            item {
                Text(stringResource(R.string.return_review_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
