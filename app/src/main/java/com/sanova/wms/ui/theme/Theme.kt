package com.sanova.wms.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Token màu SANOVA (bảng 5.2 bộ quy tắc). Màu chữ phụ #5D707A và chữ trên mint #005F5B đạt ≥ 4,5:1. */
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
    val Outline = Color(0xFF637580)
    val OutlineVariant = Color(0xFFDCE5E8)
    val Error = Color(0xFFBF3044)
    val ErrorContainer = Color(0xFFFCEEF1)
    val WarningContainer = Color(0xFFFFF1DE)
    val WarningContent = Color(0xFF9A4E0C)
    val SuccessContainer = Color(0xFFE3F4F1)
    val SuccessContent = Color(0xFF005F5B)
    val Header = Color(0xFF173542)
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
    secondaryContainer = SanovaColors.SecondaryContainer,
    onSecondaryContainer = SanovaColors.OnSecondaryContainer,
    tertiary = SanovaColors.Secondary,
    background = SanovaColors.Background,
    onBackground = SanovaColors.OnSurface,
    surface = SanovaColors.Surface,
    onSurface = SanovaColors.OnSurface,
    surfaceVariant = SanovaColors.Background,
    onSurfaceVariant = SanovaColors.OnSurfaceVariant,
    surfaceContainerLowest = SanovaColors.Surface,
    surfaceContainerLow = SanovaColors.Background,
    surfaceContainer = SanovaColors.Surface,
    surfaceContainerHigh = SanovaColors.Surface,
    surfaceContainerHighest = SanovaColors.SecondaryContainer,
    outline = SanovaColors.Outline,
    outlineVariant = SanovaColors.OutlineVariant,
    error = SanovaColors.Error,
    onError = Color.White,
    errorContainer = SanovaColors.ErrorContainer,
    onErrorContainer = SanovaColors.Error,
)

// Font hệ thống (Roboto/Noto trên Android) có đủ dấu tiếng Việt; xem docs/decisions.md về Noto Sans.
private val Family = FontFamily.SansSerif

private val SanovaTypography = Typography(
    headlineSmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    titleSmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = Family, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Family, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = Family, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

private val SanovaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

@Composable
fun SanovaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = SanovaTypography, shapes = SanovaShapes, content = content)
}
