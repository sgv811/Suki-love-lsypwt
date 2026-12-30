package com.suki.diary

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

private val AccountNamePattern = Regex("[A-Za-z0-9_.-]{3,32}")
private val RememberLoginHeight = 34.dp

internal fun Modifier.accountBackground() = drawWithCache {
    val wash = Brush.verticalGradient(
        listOf(Color(0xFFF6EDF9), Color(0xFFFFF4EE), Color(0xFFFBF5F8)),
        endY = size.height.coerceAtLeast(1f),
    )
    val glow = Brush.radialGradient(
        0f to Color(0xFFFFDCCA).copy(alpha = .8f),
        .6f to Color(0xFFF9DFE8).copy(alpha = .5f),
        1f to Color.Transparent,
        center = Offset(size.width * .5f, 178.dp.toPx()),
        radius = (size.width * .64f).coerceAtLeast(1f),
    )
    onDrawBehind {
        drawRect(wash)
        drawRect(glow)
    }
}

@Composable
private fun AccountArtwork(modifier: Modifier) {
    Image(
        painterResource(R.drawable.ic_suki_artwork),
        contentDescription = null,
        modifier = modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask = Brush.radialGradient(
                    0f to Color.Black,
                    .68f to Color.Black,
                    .86f to Color.Black.copy(alpha = .58f),
                    1f to Color.Transparent,
                    center = Offset(size.width * .5f, size.height * .51f),
                    radius = (size.minDimension * .51f).coerceAtLeast(1f),
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            },
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AccountScreen(
    profile: AppProfile?, back: () -> Unit,
    login: suspend (String, String, Boolean) -> Unit, register: suspend (String, String) -> Unit,
    onCouple: () -> Unit, serverAddress: String,
    loadSavedLogins: suspend () -> List<SavedLogin> = { emptyList() },
    initialRegistration: Boolean = false,
    initialUsername: String = "", loginMessage: String = "",
) {
    var registering by rememberSaveable(initialRegistration) { mutableStateOf(initialRegistration) }
    var username by rememberSaveable(serverAddress, initialUsername) { mutableStateOf(initialUsername) }
    var password by remember(serverAddress) { mutableStateOf("") }
    var passwordVisible by remember(serverAddress, registering) { mutableStateOf(false) }
    var rememberLogin by rememberSaveable(serverAddress) { mutableStateOf(false) }
    var savedLogins by remember(serverAddress) { mutableStateOf(emptyList<SavedLogin>()) }
    var suggestionDismissed by remember(serverAddress) { mutableStateOf(false) }
    var usernameError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var message by remember(loginMessage) { mutableStateOf(loginMessage) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val errorColor = MaterialTheme.colorScheme.error

    LaunchedEffect(serverAddress, registering, profile?.userId) {
        if (!registering && profile == null && serverAddress.isNotBlank()) savedLogins = loadSavedLogins()
    }

    fun submit() {
        if (busy) return
        val account = username.trim()
        usernameError = when {
            account.isEmpty() -> "请输入账号"
            !AccountNamePattern.matches(account) -> "账号须为 3–32 位字母、数字、下划线、点或连字符"
            else -> null
        }
        passwordError = if (password.isEmpty()) "请输入密码" else null
        formError = null
        if (usernameError != null || passwordError != null || serverAddress.isBlank()) return

        val secret = password
        val saveCredentials = rememberLogin
        val creatingAccount = registering
        focus.clearFocus()
        busy = true
        message = ""
        scope.launch {
            try {
                if (creatingAccount) {
                    register(account, secret)
                    registering = false
                    message = "注册成功，请使用刚注册的账号登录"
                } else {
                    login(account, secret, saveCredentials)
                }
                password = ""
                passwordVisible = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: MediaRequestException) {
                when {
                    creatingAccount && (error.code == "USERNAME_TAKEN" || error.status == 409) ->
                        usernameError = "该账号已注册"
                    !creatingAccount && error.code == "LOGIN_INVALID" ->
                        passwordError = "账号或密码错误，请检查后重试"
                    else -> formError = error.message?.takeIf(String::isNotBlank) ?: "操作失败，请稍后重试"
                }
            } catch (_: IOException) {
                formError = "连接失败，请检查网络和后端地址后重试"
            } catch (_: Exception) {
                formError = "操作失败，请稍后重试"
            } finally {
                busy = false
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val fontAllowance = 64.dp * (fontScale - 1f).coerceAtLeast(0f)
        val compact = maxHeight < 360.dp + fontAllowance
        val showArtwork = profile == null && maxHeight >= 440.dp + fontAllowance
        val fieldRowMinWidth = if (fontScale > 1.35f) 390.dp else 320.dp
        val fieldsAcross = compact && maxWidth >= fieldRowMinWidth
        val actionsAcross = compact && maxWidth >= 320.dp
        val rememberAcross = actionsAcross && maxWidth >= 570.dp && fontScale <= 1.35f
        val artworkSize = minOf(maxWidth * .70f, 234.dp)

        Column(Modifier.fillMaxSize()) {
            SukiPageHeader(
                if (profile != null) "我的账号" else if (registering) "注册账号" else "登录 Suki",
                back,
                height = if (compact) 48.dp else 69.dp,
            )
            Column(
                Modifier.fillMaxSize().padding(
                    horizontal = if (compact) 12.dp else 24.dp,
                    vertical = if (compact) 0.dp else 8.dp,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 8.dp),
            ) {
                // The card takes its natural height first. Only the illustration uses the remaining room.
                if (showArtwork) AccountArtwork(Modifier.weight(1f, fill = false).size(artworkSize))
                CompositionLocalProvider(LocalPeachControls provides true) {
                    Column(
                        Modifier.widthIn(max = if (rememberAcross) 560.dp else 360.dp).fillMaxWidth()
                            .logPanel(24.dp, 9.dp)
                            .padding(horizontal = if (compact) 12.dp else 18.dp, vertical = if (compact) 6.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                    ) {
                        if (profile == null) {
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                maxItemsInEachRow = if (fieldsAcross) 2 else 1,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                AccountField(
                                    "账号",
                                    "请输入账号",
                                    username,
                                    {
                                        username = it.take(32)
                                        usernameError = null
                                        passwordError = null
                                        formError = null
                                    },
                                    modifier = Modifier.weight(1f),
                                    onFocus = { suggestionDismissed = true },
                                    compact = compact,
                                    showFeedback = !fieldsAcross,
                                    errorMessage = usernameError,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                                    enabled = !busy,
                                ) { input ->
                                    FloatingOptionMenu(
                                        rowHeight = 32.dp,
                                        expanded = !registering && !suggestionDismissed && !busy,
                                        options = savedLogins.mapIndexed { index, login ->
                                            if (index == 0) "${login.username} · 上次登录" else login.username
                                        },
                                        dismiss = { suggestionDismissed = true },
                                        choose = { index ->
                                            val savedLogin = savedLogins[index]
                                            username = savedLogin.username
                                            password = savedLogin.password
                                            passwordVisible = false
                                            rememberLogin = true
                                            suggestionDismissed = true
                                            usernameError = null
                                            passwordError = null
                                            formError = null
                                        },
                                        anchor = input,
                                    )
                                }
                                AccountField(
                                    "密码",
                                    "请输入密码",
                                    password,
                                    {
                                        password = it
                                        passwordError = null
                                        formError = null
                                    },
                                    modifier = Modifier.weight(1f),
                                    onFocus = { suggestionDismissed = true },
                                    compact = compact,
                                    showFeedback = !fieldsAcross,
                                    errorMessage = passwordError,
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text, autoCorrectEnabled = false, imeAction = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { submit() }),
                                    enabled = !busy,
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }, enabled = !busy) {
                                            LogIcon(
                                                if (passwordVisible) R.drawable.account_eye_off else R.drawable.account_eye,
                                                LogMuted, Modifier.size(20.dp),
                                                label = if (passwordVisible) "隐藏密码" else "显示密码",
                                            )
                                        }
                                    },
                                )
                            }
                            val submitLabel = when {
                                busy -> if (registering) "注册中…" else "登录中…"
                                registering -> "注册"
                                else -> "登录"
                            }
                            val fieldFeedback = if (fieldsAcross) {
                                listOfNotNull(usernameError, passwordError).joinToString("\n")
                            } else null
                            AccountFeedback(fieldFeedback, errorColor)
                            val feedback = listOfNotNull(
                                formError,
                                "请先在设置的「后端状态」中配置地址".takeIf { serverAddress.isBlank() },
                                message.takeIf { it.isNotEmpty() },
                            ).joinToString("\n")
                            AccountFeedback(feedback, if (formError != null) errorColor else LogMuted)
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                maxItemsInEachRow = if (rememberAcross) 3 else if (actionsAcross) 2 else 1,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                if (!registering) RememberLoginOption(
                                    rememberLogin,
                                    enabled = !busy,
                                    modifier = if (rememberAcross) Modifier.weight(1.4f).align(Alignment.CenterVertically)
                                    else Modifier.fillMaxWidth(),
                                ) { rememberLogin = it }
                                Primary(
                                    submitLabel, ::submit,
                                    if (actionsAcross) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                                    enabled = !busy && serverAddress.isNotBlank(),
                                )
                                TextButton(
                                    onClick = {
                                        focus.clearFocus()
                                        registering = !registering
                                        message = ""
                                        password = ""
                                        usernameError = null
                                        passwordError = null
                                        formError = null
                                        rememberLogin = false
                                        suggestionDismissed = false
                                    },
                                    enabled = !busy,
                                    modifier = if (actionsAcross) Modifier.weight(1f) else Modifier,
                                ) {
                                    Text(if (registering) "已有账号，去登录" else "新用户注册",
                                        color = if (busy) LogMuted else LogOrange, fontSize = 13.sp)
                                }
                            }
                        } else {
                            Text(profile.nickname, color = LogInk)
                            Primary(if (profile.coupleId == null) "绑定情侣" else "进入情侣空间",
                                onCouple, Modifier.fillMaxWidth(), enabled = !busy)
                            if (message.isNotEmpty()) Text(message, color = LogMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RememberLoginOption(checked: Boolean, enabled: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val transition = updateTransition(checked, label = "remember login")
    val scale by transition.animateFloat(
        transitionSpec = {
            if (targetState) {
                keyframes {
                    durationMillis = 280
                    .83f at 55 using FastOutSlowInEasing
                    1.15f at 155 using FastOutSlowInEasing
                }
            } else {
                spring(dampingRatio = .72f, stiffness = 480f)
            }
        },
        label = "remember login checkbox scale",
    ) { if (it) 1f else .97f }

    Row(
        modifier.heightIn(min = RememberLoginHeight)
            .toggleable(
                value = checked, enabled = enabled, role = Role.Checkbox,
                interactionSource = null, indication = null, onValueChange = onChange,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Checkbox(
            checked = checked, onCheckedChange = null, enabled = enabled,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
            colors = CheckboxDefaults.colors(
                checkedColor = LogOrange, uncheckedColor = LogMuted, checkmarkColor = Color.White,
            ),
        )
        Text("在此设备保存账号和密码", color = LogControlInk, fontSize = 13.sp)
    }
}

@Composable
private fun AccountField(
    title: String,
    hint: String,
    value: String,
    onValueChange: (String) -> Unit,
    errorMessage: String?,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    compact: Boolean,
    showFeedback: Boolean,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    inputContainer: @Composable (input: @Composable () -> Unit) -> Unit = { input -> input() },
) {
    Column(modifier) {
        if (!compact) Text(title, color = LogInk, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        inputContainer {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() }
                    .semantics { errorMessage?.let { error(it) } },
                label = { Text(if (compact) title else hint) },
                trailingIcon = trailingIcon,
                singleLine = true,
                isError = errorMessage != null,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = PromptFieldFill,
                    unfocusedContainerColor = PromptFieldFill,
                    disabledContainerColor = PromptFieldFill,
                    errorContainerColor = PromptFieldFill,
                    focusedBorderColor = PromptAction,
                    unfocusedBorderColor = PromptFieldOutline,
                    focusedLabelColor = LogOrange,
                    unfocusedLabelColor = LogMuted,
                    cursorColor = LogOrange,
                ),
            )
        }
        if (showFeedback) AccountFeedback(errorMessage, MaterialTheme.colorScheme.error, Modifier.padding(start = 2.dp))
    }
}

@Composable
private fun AccountFeedback(message: String?, color: Color, modifier: Modifier = Modifier) {
    if (!message.isNullOrEmpty()) {
        Text(message, modifier.fillMaxWidth(), color = color, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Preview(name = "Suki 登录", widthDp = 360, heightDp = 780)
@Preview(name = "Suki 登录 · 短屏", widthDp = 360, heightDp = 540)
@Preview(name = "Suki 登录 · 紧凑窗口", widthDp = 360, heightDp = 260)
@Composable
private fun AccountLoginPreview() = AccountFormPreview(registering = false)

@Preview(name = "Suki 注册", widthDp = 360, heightDp = 780)
@Preview(name = "Suki 注册 · 短屏", widthDp = 360, heightDp = 540)
@Preview(name = "Suki 注册 · 紧凑窗口", widthDp = 360, heightDp = 260)
@Composable
private fun AccountRegistrationPreview() = AccountFormPreview(registering = true)

@Composable
private fun AccountFormPreview(registering: Boolean) = SukiTheme {
    Box(Modifier.fillMaxSize().accountBackground()) {
        AccountScreen(null, {}, { _, _, _ -> }, { _, _ -> }, {}, LocalMediaServer, initialRegistration = registering)
    }
}
