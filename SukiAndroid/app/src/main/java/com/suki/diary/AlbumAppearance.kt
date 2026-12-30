package com.suki.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AlbumCardFill = Color(0xFFFFFBF9)
private val AlbumShadow = Color(0xFFC68B7C)
internal val AlbumActionColor = Color(0xFFFA9654)

internal fun Modifier.albumPanel(radius: Dp, elevation: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return shadow(elevation, shape, clip = false, ambientColor = AlbumShadow, spotColor = AlbumShadow)
        .clip(shape).background(AlbumCardFill.copy(alpha = .88f)).border(1.dp, ColorWhite, shape)
}

@Composable
internal fun AlbumToolbarAction(
    label: String?,
    enabled: Boolean = true,
    plus: Boolean = false,
    click: () -> Unit,
) {
    val accent = plus && enabled
    Row(
        Modifier.heightIn(min = 36.dp).widthIn(min = 37.dp).press(click, enabled)
            .then(if (label == null) Modifier.semantics { contentDescription = "添加照片" } else Modifier)
            .then(if (accent) {
                Modifier.shadow(4.dp, CircleShape, clip = false, spotColor = AlbumShadow).background(AlbumActionColor, CircleShape)
            } else Modifier.albumPanel(20.dp, 5.dp))
            .padding(horizontal = if (label == null) 9.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        val color = if (accent) ColorWhite else if (enabled) LogInk else LogMuted
        if (plus) Canvas(Modifier.size(17.dp)) {
            val middle = center
            val arm = 5.5.dp.toPx()
            val stroke = 1.9.dp.toPx()
            drawLine(color, middle - Offset(arm, 0f), middle + Offset(arm, 0f), stroke, StrokeCap.Round)
            drawLine(color, middle - Offset(0f, arm), middle + Offset(0f, arm), stroke, StrokeCap.Round)
        }
        if (label != null) Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun AlbumCapacity(used: Int, capacity: Int) {
    val progress = if (capacity > 0) (used.toFloat() / capacity).coerceIn(0f, 1f) else 0f
    Row(
        Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 20.dp)
            .albumPanel(24.dp, 8.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(Modifier.size(36.dp).background(LogPeach, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            LogIcon(R.drawable.settings_photo, AlbumActionColor, Modifier.size(23.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("照片数量  $used / $capacity", color = LogControlInk, fontSize = 14.sp)
            Box(Modifier.fillMaxWidth().height(7.dp).background(Color(0xFFECE3E2), CircleShape)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }) {
                if (progress > 0f) Spacer(Modifier.fillMaxWidth(progress.coerceAtLeast(.035f))
                    .fillMaxHeight().background(AlbumActionColor, CircleShape))
            }
        }
    }
}
