package com.sanova.wms.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warehouse
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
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
import com.sanova.wms.ui.components.Fmt
import com.sanova.wms.ui.components.KeyValue
import com.sanova.wms.ui.components.NavRow
import com.sanova.wms.ui.components.PageColumn
import com.sanova.wms.ui.components.SanovaCard
import com.sanova.wms.ui.components.ScreenScaffold
import com.sanova.wms.ui.components.ScentBoxIcon
import com.sanova.wms.ui.components.TextInput
import com.sanova.wms.ui.components.errorText
import com.sanova.wms.ui.theme.SanovaColors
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

@Composable
fun LoginScreen(lastUsername: String?, vm: AuthViewModel = hiltViewModel()) {
    var username by rememberSaveable { mutableStateOf(lastUsername ?: "") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).imePadding()) {
        Column(Modifier.fillMaxWidth().background(SanovaColors.Header).statusBarsPadding().padding(Spacing.xl)) {
            ScentBoxIcon(null, size = 44.dp)
            Spacer(Modifier.size(Spacing.lg))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text(stringResource(R.string.login_tagline), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFDCE5E8))
        }
        Column(Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.titleLarge)
            vm.errorCode?.let { code ->
                val message = when (code) {
                    "OFFLINE_FIRST_LOGIN" -> stringResource(R.string.login_offline_first)
                    "SERVER_UNREACHABLE" -> stringResource(R.string.login_server_unreachable)
                    else -> errorText(code, fallback = vm.serverMessage)
                }
                Banner(BannerKind.ERROR, message)
            }
            TextInput(
                stringResource(R.string.login_username), username, { username = it.trim() }, required = true,
                error = if (submitted && username.isBlank()) stringResource(R.string.login_required_username) else null,
                trailing = { Icon(Icons.Filled.Person, contentDescription = null) },
            )
            val passwordError = if (submitted && password.isEmpty()) stringResource(R.string.login_required_password) else null
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.login_password) + " *") },
                singleLine = true,
                isError = passwordError != null,
                supportingText = passwordError?.let { { Text(it) } },
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = stringResource(if (showPassword) R.string.login_hide_password else R.string.login_show_password),
                        )
                    }
                },
                shape = MaterialTheme.shapes.small,
            )
            Button(
                onClick = {
                    submitted = true
                    if (username.isNotBlank() && password.isNotEmpty()) vm.login(username, password)
                },
                enabled = !vm.loading,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                if (vm.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Text(stringResource(R.string.login_submit))
            }
            // Chỉ bản debug: hiện địa chỉ máy chủ để phát hiện ngay khi build nhầm URL (ví dụ 10.0.2.2 trên điện thoại thật).
            if (BuildConfig.DEBUG) {
                Text(
                    stringResource(R.string.login_server_debug, BuildConfig.API_BASE_URL),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun UnlockScreen(state: SessionState.NeedsUnlock, vm: AuthViewModel = hiltViewModel()) {
    var pin by rememberSaveable { mutableStateOf("") }
    ScreenScaffold(stringResource(R.string.unlock_title), onBack = null, bottomBar = {
        BottomActions(stringResource(R.string.unlock_submit), onPrimary = { vm.unlock(pin) }, primaryEnabled = pin.length >= 6,
            secondaryText = stringResource(R.string.unlock_other_account), onSecondary = { vm.session.goToLogin() })
    }) { padding ->
        PageColumn(padding) {
            item {
                SanovaCard {
                    KeyValue(stringResource(R.string.label_employee), "${state.account.employeeCode} · ${state.account.displayName}")
                    KeyValue(stringResource(R.string.label_saved_session), stringResource(R.string.unlock_valid_until, Fmt.dateTime(state.grantExpiresAt)))
                }
            }
            item { Banner(BannerKind.OFFLINE, stringResource(R.string.unlock_offline_title), stringResource(R.string.unlock_offline_message)) }
            item {
                val error = when (val u = vm.unlockInfo) {
                    is UnlockOutcome.Wrong -> stringResource(R.string.unlock_wrong, u.remaining)
                    is UnlockOutcome.LockedUntil -> stringResource(R.string.unlock_locked, Fmt.dateTime(u.until))
                    UnlockOutcome.Expired -> stringResource(R.string.expired_grant)
                    else -> null
                }
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = v.filter { it.isDigit() }.take(8) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.unlock_pin) + " *") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
    }
}

@Composable
fun ExpiredScreen(state: SessionState.Expired, vm: AuthViewModel = hiltViewModel()) {
    ScreenScaffold(stringResource(R.string.expired_title), onBack = null, bottomBar = {
        BottomActions(stringResource(R.string.expired_login_again), onPrimary = { vm.session.goToLogin() })
    }) { padding ->
        PageColumn(padding) {
            item {
                Column(Modifier.fillMaxWidth().padding(Spacing.xl), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.size(Spacing.md))
                    Text(stringResource(R.string.expired_heading), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.expired_message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                val reason = when (state.reason) {
                    "NO_PIN" -> stringResource(R.string.expired_no_pin)
                    "GRANT_EXPIRED" -> stringResource(R.string.expired_grant)
                    "ACCOUNT_LOCKED" -> stringResource(R.string.err_account_locked)
                    else -> stringResource(R.string.expired_revoked)
                }
                Banner(BannerKind.INFO, reason)
            }
        }
    }
}

@Composable
fun WarehousePickerScreen(warehouses: List<AccountWarehouseEntity>, onPick: (String) -> Unit) {
    ScreenScaffold(stringResource(R.string.warehouse_pick_title), onBack = null) { padding ->
        PageColumn(padding) {
            items(warehouses.size) { i ->
                val w = warehouses[i]
                NavRow(w.name, "${w.code} · ${stringResource(if (w.role == "TEAM_LEADER") R.string.role_team_leader else R.string.role_employee)}",
                    Icons.Filled.Warehouse, onClick = { onPick(w.warehouseId) })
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
        PageColumn(padding) {
            item { Banner(BannerKind.INFO, stringResource(R.string.pin_rules_title), stringResource(R.string.pin_rules)) }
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
