package com.suki.diary

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

@Composable
internal fun Modifier.sukiPageBackground(custom: Bitmap? = null): Modifier {
    val painter = if (custom == null) painterResource(R.drawable.suki_page_background)
        else remember(custom) { BitmapPainter(custom.asImageBitmap()) }
    return background(Paper).paint(painter, sizeToIntrinsics = false,
        contentScale = if (custom == null) ContentScale.FillBounds else ContentScale.Crop)
}
