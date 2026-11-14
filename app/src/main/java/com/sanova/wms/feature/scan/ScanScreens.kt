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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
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
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.SelectorOption
import com.sanova.wms.ui.components.SelectorSheet
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.nav.SCAN_RESULT_KEY
import com.sanova.wms.ui.theme.SanovaColors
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
                else -> r.boxCodeOrNull()?.let { code -> productByPrefix(code.prefix)?.let { ScanFeedback.Accepted(ScanHit(code.value, it.id), R.string.scan_product_ok, it.canonicalCode) } }
                    ?: ScanFeedback.Rejected(R.string.scan_product_unknown)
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

@Composable
fun ScanScreen(nav: NavController, vm: ScanViewModel = hiltViewModel()) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted && !asked) launcher.launch(Manifest.permission.CAMERA) }
    var torch by rememberSaveable { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf<Boolean?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val projection by vm.projection.collectAsState()
    val online by vm.online.collectAsState()
    val paused = !vm.multi && vm.accepted.isNotEmpty()
    val title = stringResource(when (vm.purpose) {
        ScanPurpose.LOCATION -> R.string.scan_title_location
        ScanPurpose.PRODUCT -> R.string.scan_title_product
        else -> if (vm.multi) R.string.scan_title_multi else R.string.scan_title_box
    })
    val finish: () -> Unit = {
        nav.previousBackStackEntry?.savedStateHandle?.set(SCAN_RESULT_KEY, ArrayList(vm.accepted.map { it.encode() }))
        nav.popBackStack()
    }
    ScreenScaffold(title, onBack = { nav.popBackStack() }, bottomBar = {
        val count = vm.accepted.size
        BottomActions(
            primaryText = when {
                vm.purpose == ScanPurpose.LOCATION -> stringResource(R.string.scan_use_location)
                vm.multi -> stringResource(R.string.scan_use_n_boxes, count)
                else -> stringResource(R.string.scan_use_code)
            },
            onPrimary = finish, primaryEnabled = count > 0,
            secondaryText = if (paused) stringResource(R.string.scan_again) else stringResource(R.string.scan_manual),
            onSecondary = { if (paused) { vm.accepted.clear(); vm.feedback = null } else nav.navigate(com.sanova.wms.ui.nav.Routes.manual(vm.purpose.name)) },
        )
    }) { padding ->
        PageColumn(padding) {
            item {
                if (!granted) {
                    Column(Modifier.fillMaxWidth().background(SanovaColors.SecondaryContainer, RoundedCornerShape(12.dp)).padding(Spacing.lg)) {
                        Icon(Icons.Filled.NoPhotography, contentDescription = null, tint = SanovaColors.OnSurface)
                        Text(stringResource(R.string.scan_no_permission_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.scan_no_permission_message), style = MaterialTheme.typography.bodyMedium)
                        Row {
                            TextButton(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.scan_grant)) }
                            TextButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.scan_open_settings)) }
                        }
                    }
                } else if (cameraError != null) {
                    Banner(BannerKind.ERROR, stringResource(R.string.scan_camera_error), stringResource(R.string.scan_camera_error_hint))
                } else {
                    Box(Modifier.fillMaxWidth().height(240.dp).background(SanovaColors.Header, RoundedCornerShape(12.dp))) {
                        CameraScanner(Modifier.fillMaxSize(), paused = paused, torchOn = torch, onTorch = { hasFlash = it }, onError = { cameraError = it }) { raw ->
                            if (vm.onCode(raw)) vibrate(context)
                        }
                        Text(stringResource(if (vm.multi) R.string.scan_hint_multi else R.string.scan_hint_single), color = Color.White,
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.align(Alignment.TopStart).background(Color(0x99173542)).padding(Spacing.sm))
                        Box(Modifier.align(Alignment.BottomEnd).padding(Spacing.sm)) {
                            if (hasFlash == false) Text(stringResource(R.string.scan_no_flash), color = Color.White, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.background(Color(0x99173542)).padding(Spacing.xs))
                            else IconButton(onClick = { torch = !torch }, modifier = Modifier.background(Color(0x99173542), RoundedCornerShape(24.dp))) {
                                Icon(if (torch) Icons.Filled.FlashOff else Icons.Filled.FlashOn, tint = Color.White,
                                    contentDescription = stringResource(if (torch) R.string.scan_torch_off else R.string.scan_torch_on))
                            }
                        }
                    }
                }
            }
            vm.feedback?.let { f ->
                item {
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        when (f) {
                            is ScanFeedback.Accepted -> Banner(BannerKind.SUCCESS, stringResource(f.message, f.detail ?: ""),
                                if (vm.purpose == ScanPurpose.NEW_BOX && !online) stringResource(R.string.scan_new_box_offline) else null)
                            is ScanFeedback.Rejected -> Banner(BannerKind.WARNING, stringResource(f.message, f.arg))
                        }
                    }
                }
            }
            if (vm.accepted.isEmpty() && vm.feedback == null) item {
                EmptyState(Icons.Filled.QrCodeScanner, stringResource(R.string.scan_waiting), null)
            }
            if (vm.purpose != ScanPurpose.LOCATION && vm.purpose != ScanPurpose.PRODUCT) {
                items(vm.accepted.size) { i ->
                    val hit = vm.accepted[i]
                    val pb = projection?.byCode(hit.code)
                    BoxRow(hit.code, pb?.box?.productCode ?: vm.products.value.firstOrNull { it.id == hit.productId }?.canonicalCode ?: "",
                        pb?.box?.onShelfPcs ?: 0, pb?.box?.locationId?.let { id -> vm.locationsList().firstOrNull { it.id == id }?.code },
                        receivedDate = pb?.box?.receivedDate ?: hit.labelDate,
                        note = if (pb == null) stringResource(R.string.scan_new_box_note) else null,
                        selected = if (vm.multi) true else null, onToggle = if (vm.multi) ({ vm.accepted.removeAt(i); Unit }) else null)
                }
            }
        }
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
    ScreenScaffold(stringResource(R.string.manual_title), onBack = { nav.popBackStack() }, bottomBar = {
        if (vm.purpose != ScanPurpose.LOCATION && vm.purpose != ScanPurpose.PRODUCT) BottomActions(stringResource(R.string.scan_use_code), {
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
