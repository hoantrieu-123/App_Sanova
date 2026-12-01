package com.sanova.wms.feature.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sanova.wms.R
import com.sanova.wms.core.update.UpdateState
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing

/**
 * Thẻ cập nhật app (Trang chủ, Tài khoản): có bản mới → "Cập nhật"; đang tải → thanh tiến độ; đã tải → "Cài đặt"
 * (mở trình cài đặt của Android); chưa được phép cài APK → hướng dẫn bật quyền; lỗi → "Thử lại". Không có bản mới thì không hiện gì.
 */
@Composable
fun UpdateBanner(state: UpdateState, onUpdate: () -> Unit, onInstall: () -> Unit, modifier: Modifier = Modifier) {
    when (state) {
        UpdateState.None -> Unit
        is UpdateState.Available -> Banner(
            BannerKind.INFO,
            stringResource(R.string.update_available_title, state.info.versionName),
            state.info.notes.ifBlank { stringResource(R.string.update_available_message) },
            modifier,
            actionText = stringResource(R.string.update_action),
            onAction = onUpdate,
            icon = SanovaIcons.DownloadData,
        )
        is UpdateState.Downloading -> Column(modifier) {
            Banner(
                BannerKind.INFO,
                stringResource(R.string.update_downloading_title, state.info.versionName),
                state.progress?.let { stringResource(R.string.update_downloading_progress, "${(it * 100).toInt()}%") },
                icon = SanovaIcons.DownloadData,
            )
            val progress = state.progress
            val barModifier = Modifier.fillMaxWidth().padding(top = Spacing.xs).height(4.dp)
            if (progress == null) {
                LinearProgressIndicator(barModifier, color = SanovaColors.Primary, trackColor = SanovaColors.NeutralContainer)
            } else {
                LinearProgressIndicator(progress = { progress }, modifier = barModifier, color = SanovaColors.Primary,
                    trackColor = SanovaColors.NeutralContainer)
            }
        }
        is UpdateState.Ready -> Banner(
            BannerKind.SUCCESS,
            stringResource(R.string.update_ready_title, state.info.versionName),
            stringResource(R.string.update_ready_message),
            modifier,
            actionText = stringResource(R.string.update_install),
            onAction = onInstall,
        )
        is UpdateState.NeedsPermission -> Banner(
            BannerKind.WARNING,
            stringResource(R.string.update_permission_title),
            stringResource(R.string.update_permission_message),
            modifier,
            actionText = stringResource(R.string.update_install),
            onAction = onInstall,
        )
        is UpdateState.Failed -> Banner(
            BannerKind.WARNING,
            stringResource(R.string.update_failed_title, state.info.versionName),
            stringResource(R.string.update_failed_message),
            modifier,
            actionText = stringResource(R.string.update_retry),
            onAction = onUpdate,
        )
    }
}
