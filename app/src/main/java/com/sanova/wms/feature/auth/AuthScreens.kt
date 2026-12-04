package com.sanova.wms.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sanova.wms.BuildConfig
import com.sanova.wms.R
import com.sanova.wms.core.data.db.AccountWarehouseEntity
import com.sanova.wms.core.data.session.LoginOutcome
import com.sanova.wms.core.data.session.PinHasher
import com.sanova.wms.core.data.session.SessionManager
import com.sanova.wms.core.data.session.SessionState
import com.sanova.wms.core.data.session.UnlockOutcome
import com.sanova.wms.ui.components.Banner
import com.sanova.wms.ui.components.BannerKind
import com.sanova.wms.ui.components.BottomActions
import com.sanova.wms.ui.components.EmptyState
import com.sanova.wms.ui.components.FieldFrame
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.InfoCard
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.theme.SanovaColors
import com.sanova.wms.ui.theme.SanovaIcons
import com.sanova.wms.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class AuthViewModel @Inject constructor(val session: SessionManager) : ViewModel() {
    var loading by mutableStateOf(false)
        private set
    var errorCode by mutableStateOf<String?>(null)
        private set
    var serverMessage by mutableStateOf<String?>(null)
        private set
    var unlockInfo by mutableStateOf<UnlockOutcome?>(null)
        private set

    fun login(username: String, password: String) {
        if (loading) return
        viewModelScope.launch {
            loading = true
            errorCode = null
            when (val r = session.login(username, password)) {
                LoginOutcome.Success -> Unit
                LoginOutcome.Offline -> errorCode = "OFFLINE_FIRST_LOGIN"
                LoginOutcome.ServerUnreachable -> errorCode = "SERVER_UNREACHABLE"
                is LoginOutcome.Failed -> { errorCode = r.code; serverMessage = r.message }
            }
            loading = false
        }
    }

    fun unlock(pin: String) {
        viewModelScope.launch { unlockInfo = session.unlock(pin) }
    }
}

/**
 * M001: thanh trạng thái trắng, đầu trang #102F3D (logo 48 + chữ SANOVA Bold 36), ô nhập 52 dp bo 10 viền #DCE5E8.
 * Đầu trang cao 188 (mockup 256): bỏ phần nền trống dưới chữ SANOVA để khối đăng nhập nằm cao hơn (yêu cầu 04/12/2026).
 */
@Composable
fun LoginScreen(lastUsername: String?, vm: AuthViewModel = hiltViewModel()) {
    var username by rememberSaveable { mutableStateOf(lastUsername ?: "") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val submit = {
        submitted = true
        if (username.isNotBlank() && password.isNotEmpty()) vm.login(username, password)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Thanh trạng thái trắng cố định như mockup; chỉ phần dưới cuộn (khi bàn phím mở, đầu trang tối không trượt dưới icon trạng thái).
        Box(Modifier.fillMaxWidth().background(SanovaColors.Surface).statusBarsPadding())
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).imePadding()) {
            Column(Modifier.fillMaxWidth().height(188.dp).background(SanovaColors.LoginHeader).padding(start = Spacing.xl, top = 34.dp)) {
                Box(Modifier.size(48.dp).background(SanovaColors.Primary, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Icon(SanovaIcons.LogoBox, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.height(25.dp))
                Text(stringResource(R.string.brand_name), style = MaterialTheme.typography.displaySmall, color = Color.White)
            }
            Column(Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(horizontal = Spacing.xl)) {
                Spacer(Modifier.height(55.dp))
                Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineMedium, color = SanovaColors.OnSurface,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                vm.errorCode?.let { code ->
                    val message = when (code) {
                        "OFFLINE_FIRST_LOGIN" -> stringResource(R.string.login_offline_first)
                        "SERVER_UNREACHABLE" -> stringResource(R.string.login_server_unreachable)
                        else -> errorText(code, fallback = vm.serverMessage)
                    }
                    // Chỉ bản debug: kèm địa chỉ máy chủ khi không kết nối được để phát hiện build nhầm URL (ví dụ 10.0.2.2 trên máy thật).
                    val detail = if (BuildConfig.DIAGNOSTICS && code == "SERVER_UNREACHABLE") stringResource(R.string.login_server_debug, BuildConfig.API_BASE_URL) else null
                    Spacer(Modifier.height(Spacing.lg))
                    Banner(BannerKind.ERROR, message, detail)
                }
                Spacer(Modifier.height(40.dp))
                LoginField(
                    label = stringResource(R.string.login_username),
                    value = username,
                    onValueChange = { username = it.trim() },
                    error = if (submitted && username.isBlank()) stringResource(R.string.login_required_username) else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    trailingPadding = Spacing.lg,
                    trailing = { Icon(SanovaIcons.UserField, contentDescription = null, tint = SanovaColors.Outline, modifier = Modifier.size(20.dp)) },
                )
                Spacer(Modifier.height(19.dp))
                LoginField(
                    label = stringResource(R.string.login_password),
                    value = password,
                    onValueChange = { password = it },
                    error = if (submitted && password.isEmpty()) stringResource(R.string.login_required_password) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingPadding = 6.dp,
                    trailing = {
                        val cd = stringResource(if (showPassword) R.string.login_hide_password else R.string.login_show_password)
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = cd) { showPassword = !showPassword }
                                .semantics { contentDescription = cd },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(if (showPassword) SanovaIcons.EyeOff else SanovaIcons.Eye, contentDescription = null, tint = SanovaColors.Outline,
                                modifier = Modifier.size(20.dp))
                        }
                    },
                )
                Spacer(Modifier.height(31.dp))
                Button(
                    onClick = submit,
                    enabled = !vm.loading,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SanovaColors.Primary, contentColor = Color.White),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        Icon(SanovaIcons.Login, contentDescription = null, modifier = Modifier.align(Alignment.CenterStart).padding(start = 18.dp).size(24.dp))
                        if (vm.loading) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center).size(20.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Text(stringResource(R.string.login_submit), style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.Center))
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.xl))
            }
        }
    }
}

/** Ô nhập riêng của màn đăng nhập (M001): nhãn Bold 12 #637580, ô 52 dp bo 10 viền #DCE5E8, chữ 15 sp. */
@Composable
private fun LoginField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String?,
    keyboardOptions: KeyboardOptions,
    trailing: @Composable () -> Unit,
    trailingPadding: Dp,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = SanovaColors.Outline)
        Spacer(Modifier.height(7.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                if (error != null) this.error(error)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, color = SanovaColors.OnSurface),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interaction,
            cursorBrush = SolidColor(SanovaColors.Primary),
            decorationBox = { inner ->
                FieldFrame(
                    minHeight = 52.dp,
                    shape = RoundedCornerShape(10.dp),
                    borderColor = SanovaColors.OutlineVariant,
                    error = error != null,
                    focused = focused,
                    trailing = trailing,
                    trailingPadding = trailingPadding,
                ) { inner() }
            },
        )
        if (error != null) {
            Spacer(Modifier.height(Spacing.xs))
            Text(error, style = MaterialTheme.typography.bodyMedium, color = SanovaColors.Error)
        }
    }
}

/** M003: thông tin phiên đã lưu, banner ngoại tuyến, ô "Mật khẩu mở khóa". Nút quay lại về màn đăng nhập (đổi tài khoản). */
@Composable
fun UnlockScreen(state: SessionState.NeedsUnlock, vm: AuthViewModel = hiltViewModel()) {
    var pin by rememberSaveable { mutableStateOf("") }
    val warehouseCode by produceState<String?>(null, state.account.id) { value = vm.session.lastWarehouseCode(state.account.id) }
    ScreenScaffold(stringResource(R.string.unlock_title), onBack = { vm.session.goToLogin() }, bottomBar = {
        BottomActions(stringResource(R.string.unlock_submit), onPrimary = { vm.unlock(pin) }, primaryEnabled = pin.length >= 6)
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                InfoCard {
                    KeyValue(stringResource(R.string.label_employee), "${state.account.employeeCode} · ${state.account.displayName}")
                    KeyValue(stringResource(R.string.account_warehouse), warehouseCode ?: "—")
                    KeyValue(stringResource(R.string.label_saved_session), stringResource(R.string.unlock_session_valid))
                }
            }
            item { Banner(BannerKind.OFFLINE, stringResource(R.string.offline_title), stringResource(R.string.unlock_offline_message)) }
            item {
                val error = when (val u = vm.unlockInfo) {
                    is UnlockOutcome.Wrong -> stringResource(R.string.unlock_wrong, u.remaining)
                    is UnlockOutcome.LockedUntil -> stringResource(R.string.unlock_locked, Fmt.dateTime(u.until))
                    UnlockOutcome.Expired -> stringResource(R.string.expired_grant)
                    else -> null
                }
                TextInput(
                    stringResource(R.string.unlock_pin), pin, { v -> pin = v.filter { it.isDigit() }.take(8) }, required = true, error = error,
                    keyboardType = KeyboardType.NumberPassword, visualTransformation = PasswordVisualTransformation(),
                    keyboardActions = KeyboardActions(onDone = { if (pin.length >= 6) vm.unlock(pin) }),
                )
            }
        }
    }
}

/** M004: "Phiên đã hết hạn" căn giữa, nút "Đăng nhập lại". */
@Composable
fun ExpiredScreen(state: SessionState.Expired, vm: AuthViewModel = hiltViewModel()) {
    ScreenScaffold(stringResource(R.string.expired_title), onBack = { vm.session.goToLogin() }, bottomBar = {
        BottomActions(stringResource(R.string.expired_login_again), onPrimary = { vm.session.goToLogin() })
    }) { padding ->
        PageColumn(padding) {
            item {
                val message = if (state.reason == "ACCOUNT_LOCKED") stringResource(R.string.err_account_locked) else stringResource(R.string.expired_message)
                EmptyState(SanovaIcons.User, stringResource(R.string.expired_heading), message)
            }
        }
    }
}

@Composable
fun WarehousePickerScreen(warehouses: List<AccountWarehouseEntity>, onPick: (String) -> Unit) {
    ScreenScaffold(stringResource(R.string.warehouse_pick_title), onBack = null) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            items(warehouses.size) { i ->
                val w = warehouses[i]
                NavRow(w.name, "${w.code} · ${stringResource(if (w.role == "TEAM_LEADER") R.string.role_team_leader else R.string.role_employee)}",
                    SanovaIcons.Home, onClick = { onPick(w.warehouseId) })
            }
        }
    }
}

@Composable
fun PinSetupScreen(onDone: () -> Unit, vm: AuthViewModel = hiltViewModel()) {
    var pin by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    var saved by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ScreenScaffold(stringResource(R.string.pin_title), onBack = onDone, bottomBar = {
        BottomActions(stringResource(R.string.pin_save), onPrimary = {
            error = when {
                !PinHasher.isValidFormat(pin) -> R.string.pin_invalid
                pin != confirm -> R.string.pin_mismatch
                else -> null
            }
            if (error == null) scope.launch { saved = vm.session.setPin(pin); if (saved) onDone() }
        }, primaryEnabled = pin.isNotEmpty() && confirm.isNotEmpty())
    }) { padding ->
        PageColumn(padding, spacing = Spacing.lg) {
            item {
                TextInput(stringResource(R.string.pin_new), pin, { v -> pin = v.filter { it.isDigit() }.take(8) }, required = true,
                    keyboardType = KeyboardType.NumberPassword, error = if (error == R.string.pin_invalid) stringResource(R.string.pin_invalid) else null)
            }
            item {
                TextInput(stringResource(R.string.pin_confirm), confirm, { v -> confirm = v.filter { it.isDigit() }.take(8) }, required = true,
                    keyboardType = KeyboardType.NumberPassword, error = if (error == R.string.pin_mismatch) stringResource(R.string.pin_mismatch) else null)
            }
        }
    }
}

@Composable
fun SmallLink(text: String, onClick: () -> Unit) {
    Row { TextButton(onClick = onClick) { Text(text) } }
}
