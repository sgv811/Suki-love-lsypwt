package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val LogInk = Color(0xFF222326)
internal val LogControlInk = Color(0xFF4D4E58)
internal val LogMuted = Color(0xFF757581)
internal val LogOrange = Color(0xFFDD571A)
internal val LogPeach = Color(0xFFFBEADF)
internal val LogSurface = Color(0xFFF8F7FA)
internal val LogGradientStart = Color(0xFFFFB14F)
internal val LogGradientEnd = Color(0xFFF16B38)

internal fun Modifier.logBackground() = drawWithCache {
    val wash = Brush.verticalGradient(listOf(Color(0xFFFCF1EF), Color(0xFFF6F4F9), Color(0xFFF3F2F8)),
        endY = size.height.coerceAtLeast(1f))
    val glow = Brush.radialGradient(
        listOf(Color(0xFFFFE7D3), Color(0x00FFE7D3)),
        center = Offset(size.width * .32f, 0f), radius = size.width.coerceAtLeast(1f) * .47f,
    )
    onDrawBehind {
        drawRect(wash)
        drawOval(glow, topLeft = Offset(-size.width * .25f, -size.width * .32f),
            size = Size(size.width * .67f, size.width * .55f))
    }
}

internal fun Modifier.logPanel(radius: Dp, elevation: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return shadow(elevation, shape, clip = false, ambientColor = LogMuted, spotColor = LogMuted)
        .clip(shape)
        .background(Brush.verticalGradient(listOf(LogSurface, Color(0xFFF5F4F8))))
        .border(1.dp, Color.White.copy(alpha = .85f), shape)
}

@Composable
internal fun LogIcon(id: Int, tint: Color, modifier: Modifier = Modifier, label: String? = null) {
    Icon(painterResource(id), label, modifier, tint)
}
