@file:OptIn(ExperimentalMaterial3Api::class)

package com.sanova.wms.feature.tl

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.sanova.wms.R
import com.sanova.wms.core.data.net.ApiResult
import com.sanova.wms.core.data.net.CreateLocationRequest
import com.sanova.wms.core.data.net.LocationLabelDto
import com.sanova.wms.core.data.net.ProblemBody
import com.sanova.wms.core.data.net.UpdateLocationRequest
import com.sanova.wms.core.data.repo.Cached
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.repo.OnlineRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.DataStamp
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.LoadingBlock
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.NumberInput
import com.sanova.wms.ui.components.OfflineBanner
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SectionTitle
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.boxText
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.nav.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Lỗi thao tác máy chủ: mã ổn định + trường liên quan (nếu có). */
data class FormError(val code: String, val fields: Set<String> = emptySet())

fun problemFields(p: ProblemBody?): Set<String> {
    val d = p?.details as? JsonObject ?: return emptySet()
    val single = (d["field"] as? JsonPrimitive)?.content
    val many = (d["fields"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
    return (many + listOfNotNull(single)).toSet()
}

fun <T> ApiResult<T>.toFormError(): FormError? = when (this) {
    is ApiResult.Ok -> null
    is ApiResult.Http -> FormError(problem?.code?.ifEmpty { null } ?: "HTTP_$status", problemFields(problem))
    is ApiResult.NotSent -> FormError("OFFLINE")
    is ApiResult.MaybeSent -> FormError(reason)
}

private val shelfCodePattern = Regex("^[A-Z0-9][A-Z0-9-]{0,31}$")
private val tierCodePattern = Regex("^[A-Z0-9]{1,16}$")

/**
 * Quản lý kệ/tầng (TL): chỉ ghi khi có mạng; máy chủ kiểm tra quyền, trùng mã, sức chứa < số chỗ đang dùng, phiên bản.
 */
@HiltViewModel
class ShelfViewModel @Inject constructor(
    savedState: SavedStateHandle,
    catalog: CatalogRepository,
    private val online: OnlineRepository,
    session: SessionManager,
    connectivity: Connectivity,
) : ViewModel() {
    private val active = session.active
    val wid = active?.warehouse?.warehouseId ?: ""
    val isOnline = connectivity.online
    val shelves = catalog.shelves(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val projection = catalog.projection(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val cursor = catalog.cursor(wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val shelfId: String? = savedState["shelfId"]
    val locationId: String? = savedState["locationId"]

    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<FormError?>(null)
    var code by mutableStateOf("")
    var name by mutableStateOf("")
    var activeFlag by mutableStateOf(true)
    var tierCode by mutableStateOf("")
    var tierName by mutableStateOf("")
    var capacity by mutableStateOf("")
    val allowed = mutableStateListOf<String>()
    private var version = 0
    var occupied by mutableStateOf(0)
        private set
    var label by mutableStateOf<Cached<LocationLabelDto>?>(null)
        private set
    var loadingLabel by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            if (locationId != null) {
                val l = locations.first { list -> list.any { it.id == locationId } }.first { it.id == locationId }
                tierCode = l.tierCode; tierName = l.tierName; capacity = l.capacitySlots.toString(); activeFlag = l.active; version = l.version
                occupied = l.occupiedSlots
                allowed.addAll(l.allowedProductIds.split(',').filter { it.isNotBlank() })
            } else if (shelfId != null) {
                val s = shelves.first { list -> list.any { it.id == shelfId } }.first { it.id == shelfId }
                code = s.code; name = s.name; activeFlag = s.active; version = s.version
                val tiers = locations.value.filter { it.shelfId == shelfId }.map { it.tierCode }
                // Gợi ý mã tầng kế tiếp khi mã hiện có đều là số.
                if (tiers.isNotEmpty() && tiers.all { t -> t.all { it.isDigit() } }) tierCode = ((tiers.maxOf { it.toInt() }) + 1).toString()
                else if (tiers.isEmpty()) tierCode = "1"
            }
        }
    }

    fun saveShelf(onDone: (String) -> Unit) = viewModelScope.launch {
        error = null
        val c = code.trim().uppercase()
        val n = name.trim()
        val bad = buildSet {
            if (shelfId == null && !shelfCodePattern.matches(c)) add("code")
            if (n.isEmpty() || n.length > 64) add("name")
        }
        if (bad.isNotEmpty()) { error = FormError("VALIDATION_FAILED", bad); return@launch }
        saving = true
        val r = if (shelfId == null) online.createShelf(wid, c, n) else online.updateShelf(wid, shelfId, n, activeFlag, version)
        saving = false
        when (r) {
            is ApiResult.Ok -> onDone(r.value.id)
            else -> error = r.toFormError()
        }
    }

    fun saveTier(onDone: () -> Unit) = viewModelScope.launch {
        error = null
        val sid = shelfId ?: return@launch
        val tc = tierCode.trim().uppercase()
        val tn = tierName.trim()
        val cap = capacity.toIntOrNull()
        val bad = buildSet {
            if (locationId == null && !tierCodePattern.matches(tc)) add("tierCode")
            if (tn.isEmpty() || tn.length > 64) add("tierName")
            if (cap == null || cap < 0 || cap > 10_000) add("capacitySlots")
        }
        if (bad.isNotEmpty() || cap == null) { error = FormError("VALIDATION_FAILED", bad); return@launch }
        if (locationId != null && cap < occupied) { error = FormError("CAPACITY_BELOW_OCCUPANCY", setOf("capacitySlots")); return@launch }
        saving = true
        val r = if (locationId == null) online.createLocation(wid, sid, CreateLocationRequest(tc, tn, cap, allowed.toList()))
        else online.updateLocation(wid, locationId, UpdateLocationRequest(tn, cap, activeFlag, allowed.toList(), version))
        saving = false
        when (r) {
            is ApiResult.Ok -> onDone()
            else -> error = r.toFormError()
        }
    }

    fun loadLabel() = viewModelScope.launch {
        val id = locationId ?: return@launch
        loadingLabel = true
        label = online.label(id)
        loadingLabel = false
    }
}

@Composable
fun ShelvesScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val online by vm.isOnline.collectAsState()
    val cursor by vm.cursor.collectAsState()
    ScreenScaffold(stringResource(R.string.shelves_title), onBack = { nav.popBackStack() }, actions = {
        IconButton(onClick = { nav.navigate(Routes.shelfForm()) }, enabled = online) { Icon(Icons.Filled.Add, stringResource(R.string.shelf_add)) }
    }) { padding ->
        PageColumn(padding) {
            if (!online) item { Banner(BannerKind.OFFLINE, stringResource(R.string.shelf_offline_title), stringResource(R.string.shelf_offline_message)) }
            item { DataStamp(cursor?.lastSuccessAt) }
            if (shelves.isEmpty()) item { EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.shelves_empty), stringResource(R.string.lookup_no_cache_hint)) }
            items(shelves.size, key = { shelves[it].id }) { i ->
                val s = shelves[i]
                val locs = locations.filter { it.shelfId == s.id }
                val cap = locs.sumOf { it.capacitySlots }
                val occ = locs.sumOf { projection?.occupancy?.get(it.id) ?: it.occupiedSlots }
                NavRow(s.code + if (!s.active) " · " + stringResource(R.string.common_inactive) else "",
                    "${s.name} · " + stringResource(R.string.shelf_summary, locs.size, occ, cap), null, { nav.navigate(Routes.shelf(s.id)) })
            }
        }
    }
}

@Composable
fun ShelfDetailScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val shelves by vm.shelves.collectAsState()
    val locations by vm.locations.collectAsState()
    val projection by vm.projection.collectAsState()
    val products by vm.products.collectAsState()
    val online by vm.isOnline.collectAsState()
    val s = shelves.firstOrNull { it.id == vm.shelfId }
    ScreenScaffold(s?.code ?: stringResource(R.string.field_shelf), onBack = { nav.popBackStack() }, actions = {
        if (s != null) IconButton(onClick = { nav.navigate(Routes.shelfForm(s.id)) }, enabled = online) { Icon(Icons.Filled.Edit, stringResource(R.string.common_edit)) }
    }, bottomBar = {
        if (s != null) BottomActions(stringResource(R.string.tier_add), { nav.navigate(Routes.tierForm(s.id)) }, primaryEnabled = online && s.active,
            hint = when { !online -> stringResource(R.string.shelf_offline_message); !s.active -> stringResource(R.string.shelf_inactive_hint); else -> null })
    }) { padding ->
        PageColumn(padding) {
            if (s == null) {
                item { EmptyState(Icons.Outlined.Inventory2, stringResource(R.string.data_none), null) }
                return@PageColumn
            }
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.shelf_name), s.name)
                    KeyValue(stringResource(R.string.common_status), stringResource(if (s.active) R.string.common_active else R.string.common_inactive))
                }
            }
            val locs = locations.filter { it.shelfId == s.id }
            item { SectionTitle(stringResource(R.string.shelf_tiers, locs.size)) }
            items(locs.size, key = { locs[it].id }) { i ->
                val l = locs[i]
                val occ = projection?.occupancy?.get(l.id) ?: l.occupiedSlots
                SanovaCard(onClick = { nav.navigate(Routes.location(l.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                            Text("${l.code} · ${l.tierName}", style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.location_occupancy, occ, l.capacitySlots) +
                                (if (!l.active) " · " + stringResource(R.string.common_inactive) else ""), style = MaterialTheme.typography.bodyMedium)
                            Text(if (l.allowedProductIds.isBlank()) stringResource(R.string.location_all_products)
                                else l.allowedProductIds.split(',').mapNotNull { id -> products.firstOrNull { it.id == id }?.canonicalCode }.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { nav.navigate(Routes.label(l.id)) }) { Icon(Icons.Filled.QrCode2, stringResource(R.string.label_title)) }
                        IconButton(onClick = { nav.navigate(Routes.tierForm(s.id, l.id)) }, enabled = online) { Icon(Icons.Filled.Edit, stringResource(R.string.common_edit)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(e: FormError?) {
    if (e != null) Banner(BannerKind.ERROR, errorText(e.code), if (e.code == "VERSION_CONFLICT") stringResource(R.string.version_conflict_hint) else null)
}

@Composable
private fun ActiveSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun ShelfFormScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val online by vm.isOnline.collectAsState()
    val editing = vm.shelfId != null
    val e = vm.error
    ScreenScaffold(stringResource(if (editing) R.string.shelf_edit else R.string.shelf_add), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.common_save), { vm.saveShelf { id -> nav.popBackStack(); if (!editing) nav.navigate(Routes.shelf(id)) } },
            primaryEnabled = online, loading = vm.saving, hint = if (!online) stringResource(R.string.shelf_offline_message) else null)
    }) { padding ->
        PageColumn(padding) {
            item { ErrorBanner(e) }
            item {
                TextInput(stringResource(R.string.shelf_code), vm.code, { vm.code = it.uppercase().take(32) }, required = true, readOnly = editing,
                    supporting = stringResource(if (editing) R.string.shelf_code_locked else R.string.shelf_code_hint),
                    error = if (e != null && "code" in e.fields) errorText(e.code) else null)
            }
            item {
                TextInput(stringResource(R.string.shelf_name), vm.name, { vm.name = it.take(64) }, required = true,
                    error = if (e != null && "name" in e.fields) stringResource(R.string.err_name_required) else null)
            }
            if (editing) item {
                ActiveSwitch(stringResource(R.string.common_active), vm.activeFlag) { vm.activeFlag = it }
                Text(stringResource(R.string.shelf_deactivate_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun TierFormScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val online by vm.isOnline.collectAsState()
    val products by vm.products.collectAsState()
    val shelves by vm.shelves.collectAsState()
    val editing = vm.locationId != null
    val e = vm.error
    val shelf = shelves.firstOrNull { it.id == vm.shelfId }
    ScreenScaffold(stringResource(if (editing) R.string.tier_edit else R.string.tier_add), onBack = { nav.popBackStack() }, bottomBar = {
        BottomActions(stringResource(R.string.common_save), { vm.saveTier { nav.popBackStack() } }, primaryEnabled = online, loading = vm.saving,
            hint = if (!online) stringResource(R.string.shelf_offline_message) else null)
    }) { padding ->
        PageColumn(padding) {
            item { ErrorBanner(e) }
            item {
                TextInput(stringResource(R.string.tier_code), vm.tierCode, { vm.tierCode = it.uppercase().take(16) }, required = true, readOnly = editing,
                    supporting = if (shelf != null && vm.tierCode.isNotBlank()) stringResource(R.string.tier_location_code, "${shelf.code}-L${vm.tierCode.uppercase()}") else null,
                    error = if (e != null && "tierCode" in e.fields) errorText(e.code) else null)
            }
            item {
                TextInput(stringResource(R.string.tier_name), vm.tierName, { vm.tierName = it.take(64) }, required = true,
                    error = if (e != null && "tierName" in e.fields) stringResource(R.string.err_name_required) else null)
            }
            item {
                NumberInput(stringResource(R.string.tier_capacity), vm.capacity, { vm.capacity = it }, required = true,
                    supporting = if (editing) stringResource(R.string.tier_capacity_hint_edit, vm.occupied) else stringResource(R.string.tier_capacity_hint),
                    error = if (e != null && "capacitySlots" in e.fields) errorText(if (e.code == "CAPACITY_BELOW_OCCUPANCY") e.code else "INVALID_QUANTITY") else null)
            }
            if (editing) item { ActiveSwitch(stringResource(R.string.common_active), vm.activeFlag) { vm.activeFlag = it } }
            item { SectionTitle(stringResource(R.string.tier_allowed_products)) }
            item { Text(stringResource(R.string.tier_allowed_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(products.size, key = { products[it].id }) { i ->
                val p = products[i]
                val checked = p.id in vm.allowed
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = {
                    if (it) vm.allowed.add(p.id) else vm.allowed.remove(p.id)
                }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = null)
                    Text("${p.canonicalCode} · ${p.name}", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** Nhãn vị trí: QR tạo cục bộ bằng ZXing từ payload máy chủ cấp; chia sẻ PNG qua FileProvider (in qua ứng dụng đích). */
object LabelRenderer {
    fun render(label: LocationLabelDto, size: Int = 640): Bitmap {
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8")
        val matrix = QRCodeWriter().encode(label.qrPayload, BarcodeFormat.QR_CODE, size, size, hints)
        val textArea = 180
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        val bmp = Bitmap.createBitmap(size, size + textArea, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        val canvas = Canvas(bmp)
        val bg = Paint().apply { color = Color.WHITE }
        canvas.drawRect(0f, size.toFloat(), size.toFloat(), (size + textArea).toFloat(), bg)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textAlign = Paint.Align.CENTER; textSize = 76f; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawText(label.code, size / 2f, size + 86f, paint)
        paint.textSize = 38f
        paint.typeface = Typeface.DEFAULT
        canvas.drawText("${label.warehouseCode} · ${label.shelfCode} · ${label.tierName}", size / 2f, size + 146f, paint)
        return bmp
    }

    fun share(context: Context, bmp: Bitmap, code: String, chooserTitle: String) {
        val dir = File(context.cacheDir, "labels").apply { mkdirs() }
        val file = File(dir, "label-" + code.replace(Regex("[^A-Za-z0-9-]"), "_") + ".png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }
}

@Composable
fun LabelScreen(nav: NavController, vm: ShelfViewModel = hiltViewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.loadLabel() }
    val c = vm.label
    val label = c?.value
    val bitmap = remember(label) { label?.let { LabelRenderer.render(it) } }
    val chooser = stringResource(R.string.label_share)
    ScreenScaffold(label?.code ?: stringResource(R.string.label_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (bitmap != null && label != null) BottomActions(stringResource(R.string.label_share), { LabelRenderer.share(context, bitmap, label.code, chooser) },
            hint = stringResource(R.string.label_print_hint))
    }) { padding ->
        PageColumn(padding) {
            if (vm.loadingLabel) item { LoadingBlock(stringResource(R.string.common_loading)) }
            if (c != null && c.fromCache) item { OfflineBanner(savedAt = c.savedAt) }
            if (c != null && label == null) item { Banner(BannerKind.ERROR, stringResource(R.string.label_unavailable), errorText(c.error)) }
            if (bitmap != null && label != null) {
                item {
                    Image(bitmap.asImageBitmap(), contentDescription = stringResource(R.string.label_qr_cd, label.code), modifier = Modifier.fillMaxWidth())
                }
                item {
                    SanovaCard {
                        KeyValue(stringResource(R.string.field_location), label.code, emphasis = true)
                        KeyValue(stringResource(R.string.field_shelf), label.shelfCode)
                        KeyValue(stringResource(R.string.field_tier), label.tierName)
                        KeyValue(stringResource(R.string.field_warehouse), label.warehouseCode)
                    }
                }
            }
        }
    }
}
