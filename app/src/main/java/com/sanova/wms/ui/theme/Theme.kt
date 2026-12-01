package com.sanova.wms.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanova.wms.R

/** Token màu SANOVA, đo trực tiếp từ "Sanova Final MockUp.svg". Màu chữ phụ #5D707A và chữ trên mint #005F5B đạt ≥ 4,5:1. */
object SanovaColors {
    val Primary = Color(0xFF007F79)
    val OnPrimary = Color(0xFFFFFFFF)
    val PrimaryContainer = Color(0xFFE3F4F1)
    val OnPrimaryContainer = Color(0xFF005F5B)
    val Secondary = Color(0xFF52677C)
    val SecondaryContainer = Color(0xFFE8EEF3)
    val OnSecondaryContainer = Color(0xFF243A4C)
    val Surface = Color(0xFFFFFFFF)
    val Background = Color(0xFFF5F7F8)
    val OnSurface = Color(0xFF173542)
    val OnSurfaceVariant = Color(0xFF5D707A)
    /** Viền ô nhập, nút viền, nhãn ô đăng nhập. */
    val Outline = Color(0xFF637580)
    /** Viền thẻ, đường kẻ dưới thanh tiêu đề. */
    val OutlineVariant = Color(0xFFDCE5E8)
    /** Nền xám nhạt: banner trung tính, badge trạng thái, ô chỉ đọc, bước chưa tới. */
    val NeutralContainer = Color(0xFFEEF2F4)
    val Error = Color(0xFFBF3044)
    val ErrorContainer = Color(0xFFFCEEF1)
    val SuccessContainer = PrimaryContainer
    val SuccessContent = OnPrimaryContainer
    /** Vùng quét và mảng tối. */
    val Header = Color(0xFF173542)
    /** Đầu trang đăng nhập. */
    val LoginHeader = Color(0xFF102F3D)
}

object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

private val Scheme = lightColorScheme(
    primary = SanovaColors.Primary,
    onPrimary = SanovaColors.OnPrimary,
    primaryContainer = SanovaColors.PrimaryContainer,
    onPrimaryContainer = SanovaColors.OnPrimaryContainer,
    secondary = SanovaColors.Secondary,
    onSecondary = Color.White,
    secondaryContainer = SanovaColors.PrimaryContainer,
    onSecondaryContainer = SanovaColors.OnPrimaryContainer,
    tertiary = SanovaColors.Secondary,
    background = SanovaColors.Background,
    onBackground = SanovaColors.OnSurface,
    surface = SanovaColors.Surface,
    onSurface = SanovaColors.OnSurface,
    surfaceVariant = SanovaColors.NeutralContainer,
    onSurfaceVariant = SanovaColors.OnSurfaceVariant,
    surfaceContainerLowest = SanovaColors.Surface,
    surfaceContainerLow = SanovaColors.Background,
    surfaceContainer = SanovaColors.Surface,
    surfaceContainerHigh = SanovaColors.Surface,
    surfaceContainerHighest = SanovaColors.NeutralContainer,
    outline = SanovaColors.Outline,
    outlineVariant = SanovaColors.OutlineVariant,
    error = SanovaColors.Error,
    onError = Color.White,
    errorContainer = SanovaColors.ErrorContainer,
    onErrorContainer = SanovaColors.Error,
)

/** Noto Sans đóng gói trong app (giấy phép SIL OFL 1.1, ghi trong metadata của file font). Mockup chỉ dùng 400 và 700. */
val NotoSans = FontFamily(
    Font(R.font.noto_sans_regular, FontWeight.Normal),
    Font(R.font.noto_sans_bold, FontWeight.Bold),
)

private fun style(weight: FontWeight, size: Int, line: Int) =
    TextStyle(fontFamily = NotoSans, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

/** Cỡ chữ đo từ mockup (khớp bề rộng glyph Noto Sans). */
private val SanovaTypography = Typography(
    displaySmall = style(FontWeight.Bold, 36, 44),      // chữ SANOVA ở đầu trang đăng nhập
    headlineMedium = style(FontWeight.Bold, 27, 36),    // tiêu đề "Đăng nhập"
    headlineSmall = style(FontWeight.Bold, 24, 32),     // số đếm trên ô thống kê
    titleLarge = style(FontWeight.Bold, 22, 28),        // tiêu đề màn hình, tiêu đề hộp thoại
    titleMedium = style(FontWeight.Bold, 16, 24),       // tiêu đề mục, mã box/mã phiếu, tiêu đề ô chức năng
    titleSmall = style(FontWeight.Bold, 14, 20),        // giá trị trong thẻ thông tin, tiêu đề banner
    bodyLarge = style(FontWeight.Normal, 16, 24),       // giá trị ô nhập, nội dung hộp thoại
    bodyMedium = style(FontWeight.Normal, 14, 20),      // chữ phụ, nhãn trong thẻ thông tin
    bodySmall = style(FontWeight.Normal, 12, 16),       // metadata, thời điểm tải dữ liệu
    labelLarge = style(FontWeight.Bold, 14, 20),        // nút, nhãn ô nhập
    labelMedium = style(FontWeight.Bold, 12, 16),       // badge trạng thái, bước hiện tại, tab đang chọn
    labelSmall = style(FontWeight.Bold, 11, 16),        // chip lọc
)

private val SanovaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun SanovaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = SanovaTypography, shapes = SanovaShapes, content = content)
}
