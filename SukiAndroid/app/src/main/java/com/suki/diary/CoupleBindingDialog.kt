package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

@Composable
fun CoupleBindingDialog(
    dismiss: () -> Unit,
    createInvite: suspend (String) -> String,
    acceptInvite: suspend (String) -> Unit,
    refreshProfile: suspend () -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var issued by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(refreshProfile)

    LaunchedEffect(Unit) {
        try {
            refresh()
        } catch (_: IOException) {
            // Creating or accepting a code remains available if the initial check fails.
        }
    }

    fun submit(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        feedback = ""
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                feedback = if (error is MediaRequestException) error.message.orEmpty() else "连接失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(issued) {
        // The person who created the code can enter automatically when their partner accepts.
        if (issued.isNotEmpty()) repeat(120) {
            delay(5_000)
            try {
                refresh()
            } catch (_: IOException) {
                // The manual refresh button remains available during a network interruption.
            }
        }
    }

    SukiDialog(title = "绑定情侣", dismiss = dismiss) {
        CoupleBindingForm(
            code = code,
            changeCode = { code = it.filter { digit -> digit in '0'..'9' }.take(4) },
            issued = issued, feedback = feedback, busy = busy,
            generate = { submit { issued = createInvite(code) } },
            accept = { submit { acceptInvite(code) } },
            refresh = { submit { refreshProfile(); feedback = "尚未绑定，请确认对方已接受邀请。" } },
        )
    }
}

@Composable
private fun CoupleBindingForm(
    code: String, changeCode: (String) -> Unit, issued: String, feedback: String, busy: Boolean,
    generate: () -> Unit, accept: () -> Unit, refresh: () -> Unit,
) {
    Text("绑定后可进入情侣空间，同步双方的 SukiLog。", color = Ink, fontSize = 13.sp)
    SukiField(code, changeCode, "输入四位绑定码")
    Text("填写对方的码可接受绑定。生成绑定码时，填写四位数字可自定义，留空则随机生成。", color = Muted, fontSize = 12.sp)
    if (issued.isNotEmpty()) {
        SelectionContainer {
            Text("你的绑定码  $issued", color = Ink, fontSize = 19.sp)
        }
        Text("把绑定码发给对方，10 分钟内有效。", color = Muted, fontSize = 12.sp)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Primary("生成绑定码", generate, Modifier.weight(1f), enabled = !busy && (code.isEmpty() || code.length == 4), quiet = true)
        Primary("接受绑定", accept, Modifier.weight(1f), enabled = !busy && code.length == 4)
    }
    if (issued.isNotEmpty()) Primary("刷新绑定状态", refresh, Modifier.fillMaxWidth(), enabled = !busy, quiet = true)
    if (busy) Text("处理中…", color = Muted, fontSize = 12.sp)
    if (feedback.isNotEmpty()) Text(feedback, color = Ink, fontSize = 12.sp)
}

@Preview(name = "情侣绑定弹窗内容", widthDp = 360, showBackground = true)
@Composable
private fun CoupleBindingPreview() = SukiTheme {
    Column(Modifier.fillMaxWidth().background(Paper).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CoupleBindingForm("", {}, "0042", "", false, {}, {}, {})
    }
}
