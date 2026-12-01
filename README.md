# SANOVA Kho — app Android

App quét QR và lập phiếu kho (Kotlin, Jetpack Compose, Room, Hilt), chạy được khi mất mạng.

- Máy chủ API và web quản trị nằm ở repo riêng: [hoantrieu-123/Website_System_Sanova](https://github.com/hoantrieu-123/Website_System_Sanova).
- Tài liệu nghiệp vụ, API và đồng bộ ngoại tuyến nằm ở `docs/` của repo đó.

## Phát hành và tự cập nhật

```
git push (main) ──► GitHub Actions: build APK, ký bằng khóa debug đang dùng, kiểm tra chữ ký
                    ──► Releases: sanova-1.1.<n>.apk + version.json
Điện thoại mở app (có mạng) ──► đọc releases/latest/download/version.json
                    ──► có bản mới: nút "Cập nhật" ở Trang chủ ──► tải APK, kiểm tra SHA-256 ──► trình cài đặt Android
```

- Workflow: [.github/workflows/android.yml](.github/workflows/android.yml). Mã cập nhật trong app: [core/update/AppUpdater.kt](app/src/main/java/com/sanova/wms/core/update/AppUpdater.kt).
- **Cài đè giữ nguyên dữ liệu**: phiếu chờ gửi, PIN mở khóa ngoại tuyến và dữ liệu đã tải đều còn.
- Lần đầu cập nhật, Android hỏi quyền "Cài ứng dụng không rõ nguồn gốc" cho SANOVA. Bật một lần là xong.
- Màn **Tài khoản** hiện số phiên bản, kèm nút **Kiểm tra cập nhật**.
- Sửa riêng tệp `.md` không tạo bản mới. Chạy tay: tab **Actions** → **Android APK** → **Run workflow**.
- Releases giữ 10 bản gần nhất. Bản cũ vẫn tải được trong danh sách đó nếu cần cài lại.

### Cấu hình một lần

- Secret `ANDROID_DEBUG_KEYSTORE_BASE64` (*Settings* → *Secrets and variables* → *Actions*): nội dung base64 của `%USERPROFILE%\.android\debug.keystore`. Đây là khóa đang ký app trên điện thoại.
  - Workflow so vân tay chứng chỉ với `SIGNING_CERT_SHA256`. Sai khóa thì dừng, không phát hành bản mà điện thoại không cài đè được.
  - Đổi sang khóa khác (ví dụ khóa release) thì mọi điện thoại phải gỡ app một lần. Gửi hết phiếu trước khi gỡ.
- Điện thoại đang chạy bản cũ (versionCode 1, chưa có chức năng tự cập nhật) cài tay **một lần**:
  1. Mở trang [Releases](https://github.com/hoantrieu-123/App_System_Sanova/releases/latest) trên điện thoại.
  2. Tải `sanova-1.1.<n>.apk` rồi cài đè.

  Từ đó app tự báo bản mới.

## Build trên máy

```bash
# JDK 17+ (Android Studio đã kèm). Địa chỉ máy chủ lấy từ -P, rồi local.properties, rồi gradle.properties.
./gradlew :app:assembleDebug                      # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug -PsanovaApiBaseUrl=https://sanova-wms.duckdns.org/
./gradlew :app:testDebugUnitTest
python tools/gen_strings.py                       # sinh strings.xml VI/EN từ tools/strings_catalog.txt
```

- `local.properties` không commit. Ví dụ: `sanovaApiBaseUrl=https://sanova-wms.duckdns.org/`.
- `versionCode` là số phút tính từ 2026-01-01 (UTC) lúc build, cùng công thức với CI. Vì vậy bản build sau luôn cài đè được bản trước, kể cả xen giữa bản build trên máy và bản của GitHub.
- `-PsanovaDebuggable=true` khi cần gắn debugger hoặc Layout Inspector. Mặc định tắt để Compose chạy mượt trên máy yếu.
- `-PsanovaUpdateUrl=` (để trống) tắt tự cập nhật, ví dụ cho bản thử nghiệm nội bộ.
