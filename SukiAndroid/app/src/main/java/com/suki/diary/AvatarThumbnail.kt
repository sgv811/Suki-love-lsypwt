package com.suki.diary

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

@Composable
internal fun AvatarThumbnail(avatar: Bitmap?, modifier: Modifier = Modifier, label: String? = null) {
    Box(
        modifier.clip(CircleShape).background(Color(0xFFF5E4D7)).border(1.dp, ColorWhite, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (avatar == null) {
            LogIcon(R.drawable.log_profile, LogMuted, Modifier.size(14.dp), label)
        } else {
            Image(remember(avatar) { avatar.asImageBitmap() }, label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
