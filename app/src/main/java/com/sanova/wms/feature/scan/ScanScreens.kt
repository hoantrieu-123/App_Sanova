package com.sanova.wms.feature.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.sanova.wms.R
import com.sanova.wms.core.data.db.LocationEntity
import com.sanova.wms.core.data.db.ProductEntity
import com.sanova.wms.core.data.repo.CatalogRepository
import com.sanova.wms.core.data.session.Connectivity
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.domain.BoxCode
import com.sanova.wms.core.domain.Projection
import com.sanova.wms.core.domain.QrParser
import com.sanova.wms.core.domain.QrResult
import com.sanova.wms.core.domain.boxCodeOrNull
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.BoxRow
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.NoResults
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.ResultBanner
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScentBoxIcon
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.nav.SCAN_RESULT_KEY
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.Executors
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

/** Ngữ cảnh quét: quyết định loại mã được chấp nhận và cách kiểm tra. */
enum class ScanPurpose { NEW_BOX, EXISTING_BOX, LOOKUP_BOX, RETURN_BOX, LOCATION, PRODUCT }

/** Kết quả đã kiểm tra, mã hóa thành chuỗi để trả về màn trước. */
data class ScanHit(val code: String, val productId: String? = null, val labelDate: String? = null, val locationId: String? = null) {
    fun encode() = listOf(code, productId.orEmpty(), labelDate.orEmpty(), locationId.orEmpty()).joinToString("|")

    companion object {
        fun decode(s: String): ScanHit {
            val p = s.split('|')
            return ScanHit(p.getOrElse(0) { "" }, p.getOrNull(1)?.ifEmpty { null }, p.getOrNull(2)?.ifEmpty { null }, p.getOrNull(3)?.ifEmpty { null })
        }
    }
}

sealed interface ScanFeedback {
    data class Accepted(val hit: ScanHit, val message: Int, val detail: String? = null) : ScanFeedback
    data class Rejected(val message: Int, val arg: String = "") : ScanFeedback
}

@HiltViewModel
class ScanViewModel @Inject constructor(savedState: SavedStateHandle, catalog: CatalogRepository, session: SessionManager, connectivity: Connectivity) : ViewModel() {
    val purpose: ScanPurpose = runCatching { ScanPurpose.valueOf(savedState.get<String>("target") ?: "") }.getOrDefault(ScanPurpose.EXISTING_BOX)
    val multi: Boolean = savedState["multi"] ?: false
    private val active = session.active
    private val wid = active?.warehouse?.warehouseId ?: ""
    val warehouseCode = active?.warehouse?.code ?: ""
    val products = catalog.products().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = catalog.locations(wid).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val projection = catalog.projection(active?.account?.id ?: "", wid).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val online = connectivity.online
    val accepted = mutableStateListOf<ScanHit>()
    var feedback by mutableStateOf<ScanFeedback?>(null)

    private fun productByPrefix(prefix: String): ProductEntity? = products.value.firstOrNull { it.boxPrefix == prefix }
    private fun productByName(name: String): ProductEntity? = products.value.firstOrNull { p ->
        p.canonicalCode == name || p.aliases.split(',').any { it == "LEGACY_NAME:$name" }
    }

    /** Một mã trong nhiều frame chỉ thêm một lần; nhãn cũ chỉ là thông tin ứng viên. */
    fun evaluate(raw: String): ScanFeedback {
        val r = QrParser.parse(raw)
        if (r is QrResult.Invalid) return ScanFeedback.Rejected(R.string.scan_invalid)
        val wantsLocation = purpose == ScanPurpose.LOCATION
        if (wantsLocation && r !is QrResult.Location) return ScanFeedback.Rejected(R.string.scan_wrong_type_box)
        if (!wantsLocation && purpose != ScanPurpose.PRODUCT && r is QrResult.Location) return ScanFeedback.Rejected(R.string.scan_wrong_type_location)
        if (r is QrResult.TypedBox && r.warehouseCode != null && r.warehouseCode != warehouseCode) return ScanFeedback.Rejected(R.string.scan_wrong_warehouse)
        return when (purpose) {
            ScanPurpose.LOCATION -> {
                val loc = r as QrResult.Location
                if (loc.warehouseCode != null && loc.warehouseCode != warehouseCode) ScanFeedback.Rejected(R.string.scan_wrong_warehouse)
                else locations.value.firstOrNull { it.id == loc.locationId }?.let { ScanFeedback.Accepted(ScanHit(it.code, locationId = it.id), R.string.scan_location_ok, it.code) }
                    ?: ScanFeedback.Rejected(R.string.scan_location_unknown)
            }
            ScanPurpose.PRODUCT -> when (r) {
                is QrResult.Product -> productByName(r.productCode)?.let { ScanFeedback.Accepted(ScanHit(it.canonicalCode, it.id), R.string.scan_product_ok, it.canonicalCode) }
                    ?: ScanFeedback.Rejected(R.string.scan_product_unknown)
                // Nhãn box (mã thuần, nhãn cũ, QR box): sản phẩm suy từ tiền tố; giữ mã box và ngày trên nhãn để điền phiếu nhập.
                else -> {
                    val code = r.boxCodeOrNull() ?: return ScanFeedback.Rejected(R.string.scan_product_unknown)
                    val product = productByPrefix(code.prefix) ?: return ScanFeedback.Rejected(R.string.scan_product_unknown)
                    if (r is QrResult.LegacyLabel) {
                        val byName = productByName(r.scentName)
                        if (byName != null && byName.id != product.id) return ScanFeedback.Rejected(R.string.scan_label_conflict, code.value)
                    }
                    val date = (r as? QrResult.LegacyLabel)?.labelDate?.toString()
                    ScanFeedback.Accepted(ScanHit(code.value, product.id, date), R.string.scan_product_ok, product.canonicalCode)
                }
            }
            ScanPurpose.NEW_BOX -> {
                val code = r.boxCodeOrNull() ?: return ScanFeedback.Rejected(R.string.scan_invalid)
                val product = productByPrefix(code.prefix) ?: return ScanFeedback.Rejected(R.string.scan_prefix_unknown, code.prefix)
                if (r is QrResult.LegacyLabel) {
                    val byName = productByName(r.scentName)
                    if (byName != null && byName.id != product.id) return ScanFeedback.Rejected(R.string.scan_label_conflict, code.value)
                }
                if (projection.value?.byCode(code.value) != null) return ScanFeedback.Rejected(R.string.scan_new_box_exists, code.value)
                if (accepted.any { it.code == code.value }) return ScanFeedback.Rejected(R.string.scan_duplicate, code.value)
                val date = (r as? QrResult.LegacyLabel)?.labelDate?.toString()
                ScanFeedback.Accepted(ScanHit(code.value, product.id, date), R.string.scan_new_box_ok, "${code.value} · ${product.canonicalCode}")
            }
            ScanPurpose.EXISTING_BOX, ScanPurpose.LOOKUP_BOX -> {
                val code = r.boxCodeOrNull() ?: return ScanFeedback.Rejected(R.string.scan_invalid)
                if (accepted.any { it.code == code.value }) return ScanFeedback.Rejected(R.string.scan_duplicate, code.value)
                val pb = projection.value?.byCode(code.value) ?: return ScanFeedback.Rejected(R.string.scan_not_in_cache, code.value)
                if (purpose == ScanPurpose.EXISTING_BOX) {
                    if (!pb.onShelf) return ScanFeedback.Rejected(R.string.scan_not_on_shelf, code.value)
                    projection.value?.lockedBy?.get(pb.box.id)?.let { return ScanFeedback.Rejected(R.string.scan_in_other_pending, it) }
                }
                ScanFeedback.Accepted(ScanHit(code.value), R.string.scan_box_ok, "${code.value} · ${pb.box.productCode}")
            }
            ScanPurpose.RETURN_BOX -> {
                val code = r.boxCodeOrNull() ?: return ScanFeedback.Rejected(R.string.scan_invalid)
                ScanFeedback.Accepted(ScanHit(code.value), R.string.scan_return_box_ok, code.value)
            }
        }
    }

    fun onCode(raw: String): Boolean {
        val f = evaluate(raw)
        feedback = f
        if (f is ScanFeedback.Accepted) {
            if (!multi) accepted.clear()
            accepted.add(f.hit)
            return true
        }
        return false
    }

    fun proj(): Projection? = projection.value
    fun locationsList(): List<LocationEntity> = locations.value
}

/**
 * M026–M028, M037–M039, M082–M083: vùng camera tối bo 12 (chú thích trắng + bốn góc khung), kết quả nhận diện bên dưới;
 * nút dưới "Nhập thủ công" + nút chính ("Dùng vị trí" / "Dùng mã box" / "Dùng n box"; "Quét lại" khi mã bị từ chối).
 */
@Composable
fun ScanScreen(nav: NavController, vm: ScanViewModel = hiltViewModel()) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted && !asked) launcher.launch(Manifest.permission.CAMERA) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val projection by vm.projection.collectAsState()
    val locations by vm.locations.collectAsState()
    val paused = !vm.multi && vm.accepted.isNotEmpty()
    val rejected = vm.feedback is ScanFeedback.Rejected
    val boxPurpose = vm.purpose != ScanPurpose.LOCATION && vm.purpose != ScanPurpose.PRODUCT
    val title = stringResource(when (vm.purpose) {
        ScanPurpose.LOCATION -> R.string.scan_title_location
        ScanPurpose.PRODUCT -> R.string.scan_title_product
        else -> if (vm.multi) R.string.scan_title_multi else R.string.scan_title_box
    })
    // M053: box đã quét có thể bỏ chọn (vẫn nằm trong danh sách); chỉ box đang chọn được trả về.
    val deselected = remember { mutableStateListOf<String>() }
    val chosenHits = vm.accepted.filter { it.code !in deselected }
    val finish: () -> Unit = {
        nav.previousBackStackEntry?.savedStateHandle?.set(SCAN_RESULT_KEY, ArrayList(chosenHits.map { it.encode() }))
        nav.popBackStack()
    }
    val manual: () -> Unit = { nav.navigate(com.sanova.wms.ui.nav.Routes.manual(vm.purpose.name)) }
    ScreenScaffold(title, onBack = { nav.popBackStack() }, bottomBar = {
        val count = chosenHits.size
        when {
            !granted -> BottomActions(stringResource(R.string.scan_open_settings), onPrimary = { openAppSettings(context) },
                secondaryText = stringResource(R.string.scan_enter_code), onSecondary = manual)
            rejected && vm.accepted.isEmpty() -> BottomActions(stringResource(R.string.scan_again), onPrimary = { vm.feedback = null },
                secondaryText = stringResource(R.string.scan_manual), onSecondary = manual, secondaryWeight = 0.7f)
            else -> BottomActions(
                primaryText = when {
                    vm.purpose == ScanPurpose.LOCATION -> stringResource(R.string.scan_use_location)
                    vm.multi -> stringResource(R.string.scan_use_n_boxes, count)
                    vm.purpose == ScanPurpose.NEW_BOX -> stringResource(R.string.scan_use_box)
                    else -> stringResource(R.string.scan_use_code)
                },
                onPrimary = finish, primaryEnabled = count > 0,
                secondaryText = stringResource(R.string.scan_manual), onSecondary = manual, secondaryWeight = 0.7f,
            )
        }
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                when {
                    !granted -> NoResults(stringResource(R.string.scan_no_permission_title), stringResource(R.string.scan_no_permission_message),
                        icon = SanovaIcons.QrScan)
                    cameraError != null -> Banner(BannerKind.ERROR, stringResource(R.string.scan_camera_error), stringResource(R.string.scan_camera_error_hint))
                    else -> ScanViewport(
                        caption = if (paused) null else stringResource(when {
                            vm.multi -> R.string.scan_hint_multi
                            vm.purpose == ScanPurpose.LOCATION -> R.string.scan_hint_location
                            boxPurpose -> R.string.scan_hint_box
                            else -> R.string.scan_hint_single
                        }),
                        // Đã nhận một mã (quét đơn): chạm vào vùng camera để quét mã khác.
                        onTap = if (paused) ({ vm.accepted.clear(); vm.feedback = null }) else null,
                    ) {
                        CameraScanner(Modifier.fillMaxSize(), paused = paused, torchOn = false, onTorch = {}, onError = { cameraError = it }) { raw ->
                            if (vm.onCode(raw)) vibrate(context)
                        }
                    }
                }
            }
            if (granted) vm.feedback?.let { f ->
                item {
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        when (f) {
                            is ScanFeedback.Accepted -> AcceptedResult(vm, f, projection, locations)
                            is ScanFeedback.Rejected -> RejectedResult(f)
                        }
                    }
                }
            }
            if (vm.multi && vm.accepted.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.scan_selected_n, chosenHits.size), style = MaterialTheme.typography.titleSmall, color = SanovaColors.OnSurface,
                            modifier = Modifier.weight(1f))
                        if (deselected.isNotEmpty()) androidx.compose.material3.TextButton(onClick = { deselected.clear() }) {
                            Text(stringResource(R.string.scan_select_all), style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                        }
                    }
                }
                items(vm.accepted.size) { i ->
                    val hit = vm.accepted[i]
                    val pb = projection?.byCode(hit.code)
                    BoxRow(hit.code, pb?.box?.productCode ?: vm.products.value.firstOrNull { it.id == hit.productId }?.canonicalCode ?: "",
                        pb?.box?.onShelfPcs ?: 0, pb?.box?.locationId?.let { id -> locations.firstOrNull { it.id == id }?.let { l -> "${l.shelfCode} / ${l.tierName}" } },
                        receivedDate = pb?.box?.receivedDate ?: hit.labelDate, shelvedDate = pb?.box?.shelvedDate,
                        selected = hit.code !in deselected, onToggle = { if (hit.code in deselected) deselected.remove(hit.code) else deselected.add(hit.code) })
                }
            }
        }
    }
}

/** Vùng camera (M026): nền #173542 bo 12, cao 240; chú thích R14 trắng góc trên trái; bốn góc khung trắng nét 3 quanh ô 112 dp. */
@Composable
private fun ScanViewport(caption: String?, onTap: (() -> Unit)?, preview: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().height(240.dp).clip(shape).background(SanovaColors.Header)
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
    ) {
        preview()
        if (caption != null) Text(caption, color = Color.White, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.align(Alignment.TopStart).padding(start = Spacing.lg, top = 14.dp, end = Spacing.lg))
        Canvas(Modifier.align(Alignment.Center).size(112.dp)) {
            val arm = 22.dp.toPx()
            val s = Stroke(width = 3.dp.toPx())
            val w = size.width
            val h = size.height
            listOf(
                listOf(Offset(0f, arm), Offset(0f, 0f), Offset(arm, 0f)),
                listOf(Offset(w - arm, 0f), Offset(w, 0f), Offset(w, arm)),
                listOf(Offset(0f, h - arm), Offset(0f, h), Offset(arm, h)),
                listOf(Offset(w - arm, h), Offset(w, h), Offset(w, h - arm)),
            ).forEach { pts ->
                drawPath(Path().apply { moveTo(pts[0].x, pts[0].y); lineTo(pts[1].x, pts[1].y); lineTo(pts[2].x, pts[2].y) }, Color.White, style = s)
            }
        }
    }
}

/** Mã hợp lệ: vị trí (M028), box có sẵn (M027), box mới (M037, thẻ box), sản phẩm. */
@Composable
private fun AcceptedResult(vm: ScanViewModel, f: ScanFeedback.Accepted, projection: Projection?, locations: List<LocationEntity>) {
    val hit = f.hit
    when (vm.purpose) {
        ScanPurpose.LOCATION -> {
            val l = locations.firstOrNull { it.id == hit.locationId }
            ResultBanner(SanovaIcons.MapPin, stringResource(R.string.scan_location_recognized), listOfNotNull(
                l?.let { stringResource(R.string.scan_location_shelf_tier, it.shelfCode, it.tierName) },
                "${stringResource(R.string.scan_location_code_label)}  ${hit.code}",
                l?.let { loc -> projection?.let { "${stringResource(R.string.scan_free_label)}  ${stringResource(R.string.scan_free_value, it.free(loc))}" } },
            ))
        }
        ScanPurpose.PRODUCT -> {
            val product = vm.products.value.firstOrNull { it.id == hit.productId }?.canonicalCode
            // Quét nhãn box ở ô Sản phẩm: hiện đủ mã box, tên sản phẩm và ngày nhập lô như thẻ box M037.
            if (product != null && BoxCode.parseOrNull(hit.code) != null) ScannedBoxCard(hit, product)
            else ResultBanner(SanovaIcons.CheckCircle, stringResource(R.string.scan_product_recognized), listOf(product ?: hit.code))
        }
        ScanPurpose.NEW_BOX -> if (!vm.multi) {
            ScannedBoxCard(hit, vm.products.value.firstOrNull { it.id == hit.productId }?.canonicalCode ?: "")
        }
        else -> if (!vm.multi) {
            val pb = projection?.byCode(hit.code)
            ResultBanner(SanovaIcons.CheckCircle, stringResource(R.string.scan_box_recognized), listOfNotNull(
                pb?.let { "${hit.code} · ${it.box.productCode}" } ?: hit.code,
                pb?.box?.receivedDate?.let { "${stringResource(R.string.scan_received_label)}  ${Fmt.date(it)}" },
            ))
        }
    }
}

/** Thẻ box vừa quét (M037): icon mùi, mã box (Bold 16), tên sản phẩm, "Lô dd/MM/yyyy" khi nhãn có ngày nhập lô. */
@Composable
private fun ScannedBoxCard(hit: ScanHit, product: String) {
    SanovaCard(contentPadding = PaddingValues(Spacing.lg)) {
        Row(verticalAlignment = Alignment.Top) {
            ScentBoxIcon(product)
            Spacer(Modifier.width(Spacing.md))
            Column {
                Text(hit.code, style = MaterialTheme.typography.titleMedium, color = SanovaColors.OnSurface)
                Text(product, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.OnSurfaceVariant)
                hit.labelDate?.let {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(stringResource(R.string.scan_batch_line, Fmt.date(it)), style = MaterialTheme.typography.bodyMedium,
                        color = SanovaColors.OnSurfaceVariant)
                }
            }
        }
    }
}

/** Mã bị từ chối: khung xám; "chưa có trên thiết bị" dùng icon kính lúp (M039), còn lại icon cảnh báo (M082). */
@Composable
private fun RejectedResult(f: ScanFeedback.Rejected) {
    when (f.message) {
        R.string.scan_not_in_cache -> ResultBanner(SanovaIcons.Search, stringResource(R.string.scan_not_in_cache), listOf(stringResource(R.string.scan_not_in_cache_hint)),
            success = false)
        R.string.scan_wrong_type_box -> ResultBanner(SanovaIcons.Warning, stringResource(R.string.scan_wrong_type_box), listOf(stringResource(R.string.scan_wrong_type_box_hint)),
            success = false)
        R.string.scan_wrong_type_location -> ResultBanner(SanovaIcons.Warning, stringResource(R.string.scan_wrong_type_location),
            listOf(stringResource(R.string.scan_wrong_type_location_hint)), success = false)
        else -> ResultBanner(SanovaIcons.Warning, stringResource(f.message, f.arg), emptyList(), success = false)
    }
}

private fun openAppSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}

@Suppress("DEPRECATION")
private fun vibrate(context: Context) {
    val v = context.getSystemService(Vibrator::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(40)
}

/** Camera + ML Kit bundled (model có sẵn, quét được khi offline). Dừng nhận mã khi paused. */
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun CameraScanner(modifier: Modifier, paused: Boolean, torchOn: Boolean, onTorch: (Boolean) -> Unit, onError: (String) -> Unit, onCode: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val pausedState = rememberUpdatedState(paused)
    val onCodeState = rememberUpdatedState(onCode)
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }
    DisposableEffect(owner) {
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE, Barcode.FORMAT_CODE_128, Barcode.FORMAT_DATA_MATRIX).build(),
        )
        val executor = Executors.newSingleThreadExecutor()
        val main = Handler(Looper.getMainLooper())
        var lastRaw: String? = null
        var lastAt = 0L
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy ->
                    val media = proxy.image
                    if (media == null || pausedState.value) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes ->
                            val raw = codes.firstNotNullOfOrNull { it.rawValue } ?: return@addOnSuccessListener
                            val now = System.currentTimeMillis()
                            // Cùng một mã ở nhiều frame liên tiếp chỉ xử lý một lần.
                            if (raw == lastRaw && now - lastAt < 2500) return@addOnSuccessListener
                            lastRaw = raw
                            lastAt = now
                            main.post { if (!pausedState.value) onCodeState.value(raw) }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                p.unbindAll()
                val c = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                camera = c
                onTorch(c.cameraInfo.hasFlashUnit())
            } catch (e: Exception) {
                onError(e.javaClass.simpleName)
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            scanner.close()
            executor.shutdown()
        }
    }
    LaunchedEffect(torchOn, camera) { camera?.let { if (it.cameraInfo.hasFlashUnit()) it.cameraControl.enableTorch(torchOn) } }
    AndroidView(factory = { previewView }, modifier = modifier)
}

/** M029: nhập tay dùng chung validator với quét; vị trí chọn từ danh mục (không tạo từ văn bản tùy ý). */
@Composable
fun ManualCodeScreen(nav: NavController, vm: ScanViewModel = hiltViewModel()) {
    var value by rememberSaveable { mutableStateOf("") }
    var pickLocation by rememberSaveable { mutableStateOf(vm.purpose == ScanPurpose.LOCATION) }
    var pickProduct by rememberSaveable { mutableStateOf(vm.purpose == ScanPurpose.PRODUCT) }
    val products by vm.products.collectAsState()
    val locations by vm.locations.collectAsState()
    val done: (ScanHit) -> Unit = { hit ->
        // Màn nhập tay luôn mở từ màn quét: trả kết quả về màn đã mở quét rồi đóng cả hai.
        nav.popBackStack()
        nav.previousBackStackEntry?.savedStateHandle?.set(SCAN_RESULT_KEY, arrayListOf(hit.encode()))
        nav.popBackStack()
    }
    val boxPurpose = vm.purpose != ScanPurpose.LOCATION && vm.purpose != ScanPurpose.PRODUCT
    ScreenScaffold(stringResource(if (boxPurpose) R.string.manual_title_box else R.string.manual_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (boxPurpose) BottomActions(stringResource(R.string.manual_use), {
            if (vm.onCode(BoxCode.normalizeRaw(value))) done(vm.accepted.last())
        }, primaryEnabled = value.isNotBlank())
    }) { padding ->
        PageColumn(padding) {
            if (vm.purpose != ScanPurpose.LOCATION && vm.purpose != ScanPurpose.PRODUCT) {
                item {
                    val f = vm.feedback
                    TextInput(stringResource(R.string.manual_box_code), value, { value = it.uppercase().take(16) }, required = true,
                        supporting = stringResource(R.string.manual_box_hint), error = (f as? ScanFeedback.Rejected)?.let { stringResource(it.message, it.arg) })
                }
            } else {
                item { Text(stringResource(R.string.manual_pick_from_catalog), style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
    if (pickLocation) SelectorSheet(stringResource(R.string.field_location), locations.filter { it.active }.map { SelectorOption(it.id, "${it.shelfCode} / ${it.tierName}", it.code, search = it.code) },
        null, { o -> pickLocation = false; done(ScanHit(locations.first { it.id == o.id }.code, locationId = o.id)) }, { pickLocation = false; nav.popBackStack() })
    if (pickProduct) SelectorSheet(stringResource(R.string.field_product), products.filter { it.active }.map { SelectorOption(it.id, it.canonicalCode, "${it.boxPrefix} · ${it.shortCode}", search = "${it.canonicalCode} ${it.shortCode} ${it.boxPrefix}") },
        null, { o -> pickProduct = false; done(ScanHit(products.first { it.id == o.id }.canonicalCode, o.id)) }, { pickProduct = false; nav.popBackStack() })
}

@Suppress("unused")
private fun formatDate(iso: String?) = Fmt.date(iso)

/**
 * Nhận kết quả quét trả về qua SavedStateHandle của CHÍNH màn này (đúng back stack entry), xử lý một lần rồi xóa.
 */
@Composable
fun ScanResultEffect(nav: NavController, onHits: (List<ScanHit>) -> Unit) {
    val owner = androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current
    val entry = (owner as? androidx.navigation.NavBackStackEntry) ?: nav.currentBackStackEntry ?: return
    val handle = entry.savedStateHandle
    val result by handle.getStateFlow<ArrayList<String>?>(SCAN_RESULT_KEY, null).collectAsState()
    val latest by rememberUpdatedState(onHits)
    LaunchedEffect(result) {
        result?.let { raw ->
            handle.remove<ArrayList<String>>(SCAN_RESULT_KEY)
            latest(raw.map { ScanHit.decode(it) })
        }
    }
}
