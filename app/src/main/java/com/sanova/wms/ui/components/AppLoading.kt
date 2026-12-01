package com.sanova.wms.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sanova.wms.R
import com.sanova.wms.ui.theme.SanovaColors

private val LoadingBackground = Color(0xFFF7F9FA)
private val SpinnerTrack = Color(0xFFDEEAE8)

/**
 * Màn tải khi mở app (SANOVA_Loading 1.svg, khung 411 × 891): nền #F7F9FA; logo teal 88 × 88 bo 24 (y 293) và chữ SANOVA
 * (y 407–429) trong [R.drawable.loading_brand]; vòng xoay bán kính 11, nét 2,5, nền #DEEAE8 + cung teal (tâm y 516).
 * Cả cụm cao 235 dp, đặt theo tỉ lệ dọc của mockup (đỉnh logo ở y 293 trên màn cao 891).
 */
@Composable
fun AppLoadingScreen() {
    Box(Modifier.fillMaxSize().background(LoadingBackground)) {
        Column(Modifier.align(BiasAlignment(0f, -0.106f)), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.loading_brand), contentDescription = stringResource(R.string.app_name))
            Spacer(Modifier.height(73.75.dp))
            LoadingSpinner()
        }
    }
}

/** Vòng xoay của màn tải: cung 288° (từ đỉnh, theo chiều kim đồng hồ như mockup) quay đều 1 vòng/giây. */
@Composable
private fun LoadingSpinner() {
    val angle by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1000, easing = LinearEasing)), label = "angle",
    )
    Canvas(Modifier.size(24.5.dp).progressSemantics()) {
        val stroke = 2.5.dp.toPx()
        val radius = 11.dp.toPx()
        drawCircle(SpinnerTrack, radius = radius, style = Stroke(stroke))
        drawArc(
            SanovaColors.Primary, startAngle = -90f + angle, sweepAngle = 288f, useCenter = false,
            topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}
