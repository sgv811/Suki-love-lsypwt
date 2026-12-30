package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class ConnectionFeedback(val message: String) {
    Testing("正在测试连接…"),
    Online("连接成功，后端在线"),
    Offline("后端不可用，请检查地址和网络"),
    InvalidAddress("请填写有效的 HTTP 或 HTTPS 地址"),
    Disconnected("已断开，记录仍保存在本机"),
}

@Composable
internal fun MediaConnectionDialog(
    saved: MediaConnection, recentAddresses: List<String>, save: (MediaConnection) -> Unit, close: () -> Unit,
) {
    var presets by rememberSaveable { mutableStateOf(false) }
    SukiDialogWindow(dismiss = { if (presets) presets = false else close() }, fixedWithKeyboard = true) {
        MediaConnectionPanel(saved, recentAddresses, save, close, presets, { presets = it }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun MediaConnectionPanel(
    saved: MediaConnection, recentAddresses: List<String>, save: (MediaConnection) -> Unit, close: () -> Unit,
    presets: Boolean, onPresetsChange: (Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    var address by rememberSaveable { mutableStateOf(saved.baseUrl) }
    var detail by remember { mutableStateOf<ConnectionFeedback?>(null) }
    var testAddress by remember { mutableStateOf<String?>(null) }
    val addresses = remember(recentAddresses) { listOf(HostedMediaServer) + recentAddresses }

    LaunchedEffect(testAddress) {
        val candidate = testAddress ?: return@LaunchedEffect
        val online = MediaApi.serviceIsOnline(candidate)
        if (testAddress == candidate) {
            detail = if (online) ConnectionFeedback.Online else ConnectionFeedback.Offline
            testAddress = null
        }
    }

    fun updateAddress(value: String) {
        address = value
        testAddress = null
        detail = null
    }

    fun testConnection() {
        val candidate = normalizeMediaUrl(address)
        if (candidate == null) {
            detail = ConnectionFeedback.InvalidAddress
        } else {
            detail = ConnectionFeedback.Testing
            testAddress = candidate
        }
    }

    fun saveAddress() {
        val baseUrl = normalizeMediaUrl(address)
        if (baseUrl == null) detail = ConnectionFeedback.InvalidAddress
        else save(MediaConnection(baseUrl))
    }
    SukiDialogCard("后端连接", close, modifier, closeLabel = "关闭后端连接", content = {
        FloatingOptionMenu(
            rowHeight = 32.dp,
            expanded = presets,
            options = addresses,
            dismiss = { onPresetsChange(false) },
            choose = { index ->
                updateAddress(addresses[index])
                onPresetsChange(false)
            },
            focusable = true,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DropdownTrigger("预选地址", presets, { onPresetsChange(!presets) }, Modifier.weight(1f))
                Text("测试连接", Modifier.press(::testConnection, enabled = testAddress == null, showIndication = false)
                    .heightIn(min = 42.dp).wrapContentHeight().padding(horizontal = 6.dp),
                    color = Color(0xFF2459A8).copy(alpha = if (testAddress == null) 1f else .55f), fontSize = 13.sp)
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SukiField(address, { updateAddress(it.take(300)) }, "http:// 或 https:// 后端地址",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { saveAddress() }))
            val lineHeight = 16.sp
            val feedbackHeight = with(LocalDensity.current) { lineHeight.toDp() }
            Box(Modifier.fillMaxWidth().height(feedbackHeight).padding(start = 3.dp),
                contentAlignment = Alignment.CenterStart) {
                detail?.let { feedback ->
                    val color = when (feedback) {
                        ConnectionFeedback.Online -> Color(0xFF287347)
                        ConnectionFeedback.Offline, ConnectionFeedback.InvalidAddress -> MaterialTheme.colorScheme.error
                        else -> LogMuted
                    }
                    Text(feedback.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = color, fontSize = 12.sp, lineHeight = lineHeight,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Primary("保存", ::saveAddress, Modifier.fillMaxWidth())
        }
        if (saved.baseUrl.isNotBlank()) {
            Text("断开连接", Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(10.dp))
                .press({ save(MediaConnection()); detail = ConnectionFeedback.Disconnected }).padding(7.dp),
                color = Muted, fontSize = 12.sp)
        }
    })
}

@Preview(name = "后端连接", widthDp = 360, showBackground = true)
@Composable
private fun MediaConnectionPreview() = MediaConnectionPreviewContent(false)

@Preview(name = "后端连接 · 最近地址", widthDp = 360, heightDp = 580, showBackground = true)
@Composable
private fun MediaConnectionPresetsPreview() = MediaConnectionPreviewContent(true)

@Composable
private fun MediaConnectionPreviewContent(expanded: Boolean) = SukiTheme {
    var saved by remember { mutableStateOf(MediaConnection()) }
    var presets by remember { mutableStateOf(expanded) }
    Box(Modifier.padding(12.dp)) {
        MediaConnectionPanel(
            saved = saved, recentAddresses = listOf(LocalMediaServer), save = { saved = it }, close = {}, presets = presets,
            onPresetsChange = { presets = it }, modifier = Modifier.fillMaxWidth(),
        )
    }
}

