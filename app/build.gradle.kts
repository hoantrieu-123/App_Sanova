import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Không hardcode IP cá nhân: URL lấy theo môi trường. Thứ tự ưu tiên: -P trên dòng lệnh
// > local.properties (riêng từng máy, không commit; Android Studio cũng đọc) > gradle.properties.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.reader(Charsets.UTF_8)?.use { load(it) }
}
fun apiBaseUrl(name: String, default: String): String {
    val raw = gradle.startParameter.projectProperties[name] ?: localProperties.getProperty(name) ?: findProperty(name) as String? ?: default
    return raw.trim().let { if (it.endsWith("/")) it else "$it/" } // Retrofit yêu cầu baseUrl kết thúc bằng "/"
}
val debugApiBaseUrl = apiBaseUrl("sanovaApiBaseUrl", "http://10.0.2.2:8080/")
val releaseApiBaseUrl = apiBaseUrl("sanovaReleaseApiBaseUrl", "https://sanova.invalid/")
require(releaseApiBaseUrl.startsWith("https://")) { "sanovaReleaseApiBaseUrl must use https:// (got $releaseApiBaseUrl)" }

// Ký bản release: keystore và mật khẩu KHÔNG nằm trong repo. Đặt trong local.properties hoặc -P:
// sanovaKeystoreFile (đường dẫn tuyệt đối), sanovaKeyAlias; mật khẩu qua sanovaKeystorePassword/sanovaKeyPassword
// hoặc biến môi trường SANOVA_KEYSTORE_PASSWORD/SANOVA_KEY_PASSWORD. Không có keystore → APK release chưa ký.
fun localProp(name: String): String? =
    gradle.startParameter.projectProperties[name] ?: localProperties.getProperty(name) ?: findProperty(name) as String?
val releaseKeystore = localProp("sanovaKeystoreFile")?.trim()?.takeIf { it.isNotEmpty() }?.let { file(it) }

// app-debug.apk là bản đang cài cho kho, nên mặc định KHÔNG bật cờ debuggable: Compose chạy ở chế độ tối ưu (ART biên dịch,
// dùng baseline profile của thư viện, không ghi thông tin inspector cho từng modifier) → cuộn/chạm/chuyển màn mượt hơn rõ trên máy yếu.
// Cần gắn debugger hoặc Layout Inspector: build với -PsanovaDebuggable=true (hoặc đặt trong local.properties).
val debuggableDebug = localProp("sanovaDebuggable")?.trim()?.toBoolean() ?: false

// Phiên bản. GitHub Actions truyền -PsanovaVersionCode/-PsanovaVersionName (repo App_System_Sanova, .github/workflows/android.yml).
// Máy dev không truyền: versionCode = số phút từ 2026-01-01 (UTC) lúc build, cùng công thức với CI. Nhờ vậy bản build sau luôn
// cài đè được bản build trước (Android không cho hạ versionCode), và app tự cập nhật so sánh đúng thứ tự.
val appVersionCode = localProp("sanovaVersionCode")?.trim()?.toIntOrNull()
    ?: (System.currentTimeMillis() / 60_000L - 29_453_760L).toInt() // 29_453_760 = số phút tới 2026-01-01T00:00Z
val appVersionName = localProp("sanovaVersionName")?.trim()?.takeIf { it.isNotEmpty() } ?: "1.1.0-dev"
// Nơi app hỏi bản mới (để trống = tắt tự cập nhật): version.json của bản phát hành mới nhất trên GitHub Releases.
val updateInfoUrl = localProp("sanovaUpdateUrl")?.trim()
    ?: "https://github.com/hoantrieu-123/App_System_Sanova/releases/latest/download/version.json"

android {
    namespace = "com.sanova.wms"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.sanova.wms"
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", "\"$debugApiBaseUrl\"")
        buildConfigField("String", "UPDATE_INFO_URL", "\"$updateInfoUrl\"")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                require(releaseKeystore.isFile) { "sanovaKeystoreFile not found: $releaseKeystore" }
                storeFile = releaseKeystore
                storePassword = localProp("sanovaKeystorePassword") ?: System.getenv("SANOVA_KEYSTORE_PASSWORD")
                keyAlias = localProp("sanovaKeyAlias") ?: "sanova"
                keyPassword = localProp("sanovaKeyPassword") ?: System.getenv("SANOVA_KEY_PASSWORD")
                    ?: storePassword
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = debuggableDebug
            // Log HTTP mức BASIC và hiện địa chỉ máy chủ khi không kết nối được: giữ cho bản debug dù đã tắt debuggable.
            buildConfigField("boolean", "DIAGNOSTICS", "true")
        }
        release {
            buildConfigField("boolean", "DIAGNOSTICS", "false")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Bản phát hành chỉ dùng HTTPS; truyền -PsanovaReleaseApiBaseUrl=https://...
            buildConfigField("String", "API_BASE_URL", "\"$releaseApiBaseUrl\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
