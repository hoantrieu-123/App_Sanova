package com.sanova.wms.core.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.sanova.wms.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** version.json mà GitHub Actions đăng kèm mỗi bản APK trên Releases của repo app. */
@Serializable
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val notes: String = "",
)

sealed interface UpdateState {
    data object None : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float?) : UpdateState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState
    /** Android chưa cho app cài APK ("Cài ứng dụng không rõ nguồn gốc"): mở cài đặt, người dùng bật rồi bấm Cài đặt lại. */
    data class NeedsPermission(val info: UpdateInfo, val file: File) : UpdateState
    data class Failed(val info: UpdateInfo) : UpdateState
}

/** Kết quả lần kiểm tra gần nhất, để màn Tài khoản báo "đang dùng bản mới nhất" khi người dùng tự kiểm tra. */
enum class UpdateCheck { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, ERROR }

/**
 * Tự cập nhật app (cài ngoài Play Store). Mỗi lần push lên nhánh main, GitHub Actions build APK, ký bằng cùng khóa với bản
 * đang cài, rồi đăng lên Releases kèm version.json. App so versionCode; có bản mới thì tải APK, kiểm tra SHA-256 và mở trình
 * cài đặt của Android. Người dùng bấm Cài đặt; cài đè giữ nguyên dữ liệu và phiếu chờ gửi trên máy.
 *
 * Dùng OkHttpClient riêng: client của API tự gắn token đăng nhập, không được gửi token đó sang GitHub.
 * Chỉ nhận APK từ đúng trang Releases của repo trong BuildConfig.UPDATE_INFO_URL; Android còn tự từ chối bản ký bằng khóa khác.
 */
@Singleton
class AppUpdater @Inject constructor(@ApplicationContext private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.cacheDir, "updates")
    private var lastCheckAt = 0L

    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private val _checkStatus = MutableStateFlow(UpdateCheck.IDLE)
    val checkStatus: StateFlow<UpdateCheck> = _checkStatus.asStateFlow()

    val versionName: String = packageInfo().versionName.orEmpty()
    private val versionCode: Long = PackageInfoCompat.getLongVersionCode(packageInfo())

    /** Kiểm tra bản mới; tự động thì tối đa một lần mỗi 30 phút, người dùng bấm (force) thì kiểm tra ngay. */
    fun checkForUpdate(force: Boolean = false) {
        val url = BuildConfig.UPDATE_INFO_URL
        val now = System.currentTimeMillis()
        if (url.isBlank() || _state.value is UpdateState.Downloading || _checkStatus.value == UpdateCheck.CHECKING) return
        if (!force && now - lastCheckAt < CHECK_INTERVAL_MS) return
        lastCheckAt = now
        _checkStatus.value = UpdateCheck.CHECKING
        scope.launch {
            val info = runCatching { fetchInfo(url) }.getOrNull()
            when {
                info == null -> _checkStatus.value = UpdateCheck.ERROR
                info.versionCode <= versionCode || !fromReleases(info.apkUrl, url) -> {
                    _state.value = UpdateState.None
                    _checkStatus.value = UpdateCheck.UP_TO_DATE
                    cleanup(keep = null)
                }
                else -> {
                    // Đang có đúng bản này (đã tải, chờ cài, lỗi chờ thử lại): giữ nguyên trạng thái.
                    if (_state.value.info()?.versionCode != info.versionCode) _state.value = UpdateState.Available(info)
                    _checkStatus.value = UpdateCheck.AVAILABLE
                }
            }
        }
    }

    /** Tải bản đang có, kiểm tra SHA-256, xong thì mở trình cài đặt. Tải trong phạm vi của app nên rời màn hình không bị hủy. */
    fun downloadAndInstall() {
        val info = when (val s = _state.value) {
            is UpdateState.Available -> s.info
            is UpdateState.Failed -> s.info
            else -> return
        }
        _state.value = UpdateState.Downloading(info, null)
        scope.launch {
            val file = runCatching { download(info) }.getOrNull()
            if (file == null) {
                _state.value = UpdateState.Failed(info)
                return@launch
            }
            _state.value = UpdateState.Ready(info, file)
            withContext(Dispatchers.Main) { install() }
        }
    }

    /** Mở trình cài đặt của Android cho bản đã tải. Chưa được phép cài APK thì mở trang cài đặt quyền đó. */
    fun install() {
        val (info, file) = when (val s = _state.value) {
            is UpdateState.Ready -> s.info to s.file
            is UpdateState.NeedsPermission -> s.info to s.file
            else -> return
        }
        if (!file.isFile) {
            _state.value = UpdateState.Available(info)
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                _state.value = UpdateState.NeedsPermission(info, file)
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return
            }
            _state.value = UpdateState.Ready(info, file)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: ActivityNotFoundException) {
            _state.value = UpdateState.Failed(info)
        } catch (_: SecurityException) {
            _state.value = UpdateState.Failed(info)
        }
    }

    private suspend fun fetchInfo(url: String): UpdateInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        http.newCall(request).execute().use { res ->
            check(res.isSuccessful) { "HTTP ${res.code}" }
            json.decodeFromString(UpdateInfo.serializer(), res.body!!.string())
        }
    }

    private fun download(info: UpdateInfo): File {
        dir.mkdirs()
        val target = File(dir, "sanova-${info.versionCode}.apk")
        val part = File(dir, "sanova-${info.versionCode}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { res ->
            check(res.isSuccessful) { "HTTP ${res.code}" }
            val body = res.body!!
            val total = body.contentLength().takeIf { it > 0 }
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        if (total != null && done - shown >= total / 50) {
                            shown = done
                            _state.value = UpdateState.Downloading(info, done.toFloat() / total)
                        }
                    }
                }
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (!hex.equals(info.sha256, ignoreCase = true)) {
            part.delete()
            error("SHA-256 mismatch")
        }
        target.delete()
        check(part.renameTo(target)) { "rename failed" }
        cleanup(keep = target)
        return target
    }

    /** Xóa APK cũ đã tải (bản đã cài xong hoặc bản cũ hơn). */
    private fun cleanup(keep: File?) {
        dir.listFiles()?.filter { it != keep }?.forEach { it.delete() }
    }

    private fun fromReleases(apkUrl: String, infoUrl: String): Boolean =
        apkUrl.startsWith(infoUrl.substringBefore("/releases/") + "/releases/download/")

    @Suppress("DEPRECATION")
    private fun packageInfo(): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }

    private fun UpdateState.info(): UpdateInfo? = when (this) {
        UpdateState.None -> null
        is UpdateState.Available -> info
        is UpdateState.Downloading -> info
        is UpdateState.Ready -> info
        is UpdateState.NeedsPermission -> info
        is UpdateState.Failed -> info
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 30 * 60_000L
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
