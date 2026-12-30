package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SettingsInk = Color(0xFF19191B)
internal val SettingsMuted = Color(0xFF6D6D74)
private val SettingsCardColor = Color(0xFFFCFAFB)

internal enum class SettingsIcon(val drawable: Int, val tint: Color, val fill: Color) {
    Background(R.drawable.settings_photo, Color(0xFFDA790C), Color(0xFFFAF1E2)),
    UnifiedBackground(R.drawable.settings_unified_background, Color(0xFFDA790C), Color(0xFFFAF1E2)),
    Reminder(R.drawable.settings_bell, Color(0xFFEB660F), Color(0xFFFBEDE0)),
    Time(R.drawable.settings_clock, Color(0xFF3051BE), Color(0xFFE7EBFD)),
    Timeline(R.drawable.log_camera, Color(0xFF6856CA), Color(0xFFF0EBFC)),
    Update(R.drawable.settings_refresh, Color(0xFF1C967A), Color(0xFFE0F4ED)),
    Logout(R.drawable.settings_logout, Color(0xFF5F6675), Color(0xFFF0F0F2)),
    Server(R.drawable.settings_server, Color(0xFFD7447A), Color(0xFFFBE6EE)),
}

@Composable
internal fun SukiPageHeader(title: String, back: () -> Unit, height: Dp = 69.dp) {
    Box(Modifier.fillMaxWidth().height(height)) {
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 16.dp).size(44.dp)
                .press(back).clip(CircleShape).background(SettingsCardColor),
            contentAlignment = Alignment.Center,
        ) {
            LogIcon(R.drawable.log_chevron, SettingsInk, Modifier.size(25.dp).graphicsLayer { rotationZ = 90f }, "返回")
        }
        Text(title, Modifier.align(Alignment.Center), color = SettingsInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().shadow(9.dp, shape, clip = false, ambientColor = SettingsMuted, spotColor = SettingsMuted)
            .clip(shape).background(SettingsCardColor),
        content = content,
    )
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 17.dp), color = Color(0xFFECE9EC))
}

@Composable
internal fun SettingsRow(
    label: String,
    icon: SettingsIcon,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 65.dp).padding(horizontal = 17.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(icon.fill), contentAlignment = Alignment.Center) {
            LogIcon(icon.drawable, icon.tint, Modifier.size(23.dp))
        }
        Text(label, Modifier.weight(1f).padding(start = 15.dp, end = 9.dp),
            color = SettingsInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        trailing()
    }
}

@Composable
internal fun SettingChoice(
    label: String, icon: SettingsIcon, detail: String, enabled: Boolean = true, click: () -> Unit,
) {
    SettingsRow(label, icon, Modifier.press(click, enabled)) {
        Row(Modifier.widthIn(max = 132.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(detail, Modifier.weight(1f, fill = false), color = SettingsMuted, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            LogIcon(R.drawable.log_chevron, SettingsMuted, Modifier.size(15.dp).graphicsLayer { rotationZ = -90f })
        }
    }
}

@Composable
internal fun ServiceStatusBadge(online: Boolean?, configured: Boolean) {
    val (label, color, background) = when {
        !configured -> Triple("未配置", SettingsMuted, Color(0xFFF0EEF1))
        online == null -> Triple("检查中", SettingsMuted, Color(0xFFF0EEF1))
        online -> Triple("在线", Color(0xFF287347), Color(0xFFE7F4EB))
        else -> Triple("不可用", Color(0xFFC92222), Color(0xFFFCE9E9))
    }
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(background).padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics { contentDescription = "后端服务：$label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
