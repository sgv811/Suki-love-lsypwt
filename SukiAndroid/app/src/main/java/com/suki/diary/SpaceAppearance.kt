package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class SpaceDestination(
    val title: String,
    val subtitle: String,
    val artwork: Int,
    val tint: Color,
    val shade: Color,
    val accent: Color,
) {
    Album("恋爱相册", "记录我们的点滴", R.drawable.space_album_art,
        Color(0xFFFFEBDD), Color(0xFFFAF0E7), Color(0xFFFFAC43)),
    Anniversary("纪念日", "重要日子不再错过", R.drawable.space_anniversary_art,
        Color(0xFFFCE7EC), Color(0xFFFCF0F2), Color(0xFFFF8C9D)),
}

@Composable
internal fun SpaceShortcut(destination: SpaceDestination, modifier: Modifier, click: () -> Unit) {
    val shape = RoundedCornerShape(21.dp)
    Column(
        modifier.heightIn(min = 137.dp).press(click, showIndication = false)
            .shadow(9.dp, shape, clip = false, ambientColor = destination.accent, spotColor = destination.accent)
            .clip(shape).background(Brush.linearGradient(listOf(destination.tint, destination.shade)))
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        Sticker(destination.artwork, Modifier.size(width = 72.dp, height = 60.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(destination.title, color = LogInk, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp)
                Text(destination.subtitle, color = LogMuted, fontSize = 12.sp, lineHeight = 17.sp)
            }
            Box(Modifier.size(24.dp).background(destination.accent.copy(alpha = .10f), CircleShape),
                contentAlignment = Alignment.Center) {
                LogIcon(R.drawable.log_chevron, LogInk, Modifier.size(13.dp).graphicsLayer { rotationZ = -90f })
            }
        }
    }
}
