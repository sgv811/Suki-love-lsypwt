package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

@Composable
fun AccountScreen(
    profile: AppProfile?, back: () -> Unit,
    login: suspend (String, String) -> Unit, register: suspend (String, String) -> Unit,
    logout: suspend () -> Unit, onCouple: () -> Unit,
    serverAddress: String, saveServer: (String) -> Unit,
    initialRegistration: Boolean = false,
    initialUsername: String = "", loginMessage: String = "",
) {
    var registering by remember(initialRegistration) { mutableStateOf(initialRegistration) }
    var username by remember(initialUsername) { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    var showConnection by remember { mutableStateOf(false) }
    var message by remember(loginMessage) { mutableStateOf(loginMessage) }
    var busy by remember { mutableStateOf(false) }
    var retryConnection by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    fun run(accountSubmit: Boolean = false, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        retryConnection = false
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                retryConnection = accountSubmit && when (error) {
                    is MediaRequestException -> error.status in setOf(408, 502, 503, 504)
                    is IOException -> true
                    else -> false
                }
                message = when {
                    error is MediaRequestException -> error.message.orEmpty()
                    retryConnection -> "连接失败，请确认后端已启动，手机能访问这个地址。"
                    else -> "操作失败，请稍后重试"
                }
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxSize().background(Paper).paperTexture()) {
        Bar(if (profile != null) "我的账号" else if (registering) "注册账号" else "登录 Suki", back)
        Column(
            Modifier.fillMaxWidth().weight(1f)
                .verticalScroll(scrollState).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (profile == null) {
                SukiField(username, { username = it.take(32) }, "账号")
                SukiField(password, { password = it }, "密码", visualTransformation = PasswordVisualTransformation())
                val submitLabel = if (retryConnection) "连接重试" else if (registering) "注册" else "登录"
                Primary(submitLabel, {
                    run(accountSubmit = true) {
                        if (registering) {
                            register(username, password)
                            registering = false
                            password = ""
                            message = "注册成功，请使用刚注册的账号登录"
                        } else {
                            login(username, password)
                            password = ""
                        }
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy && serverAddress.isNotBlank() &&
                    username.isNotBlank() && password.isNotEmpty())
                Primary(if (registering) "已有账号，去登录" else "新用户注册",
                    { registering = !registering; message = ""; password = ""; retryConnection = false },
                    Modifier.fillMaxWidth(), enabled = !busy, quiet = true)
                Text(
                    "设置后端地址",
                    Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp))
                        .press({ showConnection = true }).padding(horizontal = 12.dp, vertical = 5.dp),
                    color = Color(0xFF8A7665), fontSize = 12.sp,
                )
            } else {
                Text(profile.nickname, color = Ink)
                Primary(if (profile.coupleId == null) "绑定情侣" else "进入情侣空间",
                    onCouple, Modifier.fillMaxWidth(), enabled = !busy)
                Primary("退出登录", { run(action = logout) }, Modifier.fillMaxWidth(), enabled = !busy, quiet = true)
            }
            if (busy) Text("处理中…", color = Muted)
            if (message.isNotEmpty()) Text(message, color = Ink)
        }
    }
    if (showConnection && profile == null) Dialog(
        onDismissRequest = { showConnection = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
            MediaConnectionPanel(
                saved = MediaConnection(serverAddress),
                save = { connection ->
                    saveServer(connection.baseUrl)
                    showConnection = false
                    message = "后端地址已保存"
                },
                close = { showConnection = false },
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            )
        }
    }
}

@Preview(name = "Suki 登录", widthDp = 360, heightDp = 780)
@Composable
private fun AccountLoginPreview() = AccountFormPreview(registering = false)

@Preview(name = "Suki 注册", widthDp = 360, heightDp = 780)
@Composable
private fun AccountRegistrationPreview() = AccountFormPreview(registering = true)

@Composable
private fun AccountFormPreview(registering: Boolean) = SukiTheme {
    AccountScreen(null, {}, { _, _ -> }, { _, _ -> }, {}, {}, LocalMediaServer, {}, initialRegistration = registering)
}
