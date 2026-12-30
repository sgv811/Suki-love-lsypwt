package com.suki.diary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.IOException

internal fun readImageExif(context: Context, uri: Uri): ExifInterface? = try {
    context.contentResolver.openInputStream(uri)?.use(::ExifInterface)
} catch (_: IOException) {
    null
}

internal fun decodeSelectedPhoto(
    context: Context,
    uri: Uri,
    maxSide: Int,
    maxPixels: Long,
    exif: ExifInterface? = readImageExif(context, uri),
): Bitmap {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("无法读取选中的照片")
    val options = sampledPhotoOptions(bounds, maxSide, maxPixels)
    val source = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IOException("无法读取选中的照片")
    val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setScale(-1f, 1f); postRotate(270f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setScale(-1f, 1f); postRotate(90f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
        }
    }
    if (matrix.isIdentity) return source
    var result: Bitmap? = null
    try {
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true).also { result = it }
    } finally {
        if (result !== source) source.recycle()
    }
}

internal fun sampledPhotoOptions(
    bounds: BitmapFactory.Options,
    maxSide: Int,
    maxPixels: Long = Long.MAX_VALUE,
): BitmapFactory.Options {
    val width = bounds.outWidth.toLong()
    val height = bounds.outHeight.toLong()
    var sample = 1
    while ((width + sample - 1) / sample > maxSide || (height + sample - 1) / sample > maxSide ||
        ((width + sample - 1) / sample) * ((height + sample - 1) / sample) > maxPixels) {
        sample *= 2
    }
    return BitmapFactory.Options().apply { inSampleSize = sample }
}
