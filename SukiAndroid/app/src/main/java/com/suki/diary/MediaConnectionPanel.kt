package com.suki.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URI

@Composable
fun MediaConnectionPanel(
    saved: MediaConnection, save: (MediaConnection) -> Unit, close: () -> Unit, modifier: Modifier = Modifier,
) {
    var address by rememberSaveable { mutableStateOf(saved.baseUrl.ifBlank { LocalMediaServer }) }
    var presets by rememberSaveable { mutableStateOf(false) }
    var detail by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(23.dp)
    Column(
        modifier.shadow(6.dp, shape).clip(shape).background(Color(0xFFFFFBF3)).paperTexture()
            .border(1.4.dp, Color(0xFFC99869), shape).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Sticker(R.drawable.sk_camera, Modifier.size(34.dp))
            Text("后端连接", Modifier.weight(1f).padding(start = 8.dp), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            VideoControl("关闭后端连接", "×", diameter = 27.dp, click = close)
        }
        Primary(if (presets) "预选地址 ▴" else "预选地址 ▾", { presets = !presets }, Modifier.fillMaxWidth(), quiet = true)
        AnimatedVisibility(presets, enter = expandVertically(), exit = shrinkVertically()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val options = listOf("本机 8080（ADB 转发）" to LocalMediaServer, "love.lsypwt.xyz" to HostedMediaServer)
                for ((label, url) in options) {
                    Text(
                        label, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PaleGold)
                            .press({ address = url; presets = false; detail = "" }).padding(11.dp),
                        color = Ink, fontSize = 13.sp,
                    )
                }
            }
        }
        SukiField(address, { address = it.take(300); detail = "" }, "http:// 或 https:// 后端地址")
        if (detail.isNotEmpty()) Text(detail, color = Ink, fontSize = 12.sp)
        Primary("保存", {
            val baseUrl = normalizeMediaUrl(address)
            if (baseUrl == null) detail = "请填写有效的 HTTP 或 HTTPS 地址"
            else save(MediaConnection(baseUrl))
        }, Modifier.fillMaxWidth())
        if (saved.baseUrl.isNotBlank()) {
            Text("断开连接", Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(10.dp))
                .press({ save(MediaConnection()); detail = "已断开，记录仍保存在本机" }).padding(7.dp), color = Muted, fontSize = 12.sp)
        }
    }
}

@Preview(name = "后端连接", widthDp = 360, showBackground = true)
@Composable
private fun MediaConnectionPreview() = SukiTheme {
    var saved by remember { mutableStateOf(MediaConnection()) }
    Box(Modifier.padding(12.dp)) {
        MediaConnectionPanel(
            saved = saved, save = { saved = it }, close = {}, modifier = Modifier.fillMaxWidth(),

        )
    }
}

