package com.suki.diary

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface GalleryWrite {
    data class Clip(val file: File, val temporary: Boolean = false) : GalleryWrite
    data class Photo(val bitmap: Bitmap) : GalleryWrite
}

suspend fun writeToGallery(context: Context, request: GalleryWrite): Uri? = withContext(Dispatchers.IO) {
    val timestamp = System.currentTimeMillis()
    val displayName = if (request is GalleryWrite.Photo) "Suki-Avatar-$timestamp.png" else "SukiLog-$timestamp.mp4"
    val directory = if (request is GalleryWrite.Photo) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES
    val volume = if (request is GalleryWrite.Photo) MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    @Suppress("DEPRECATION")
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, if (request is GalleryWrite.Photo) "image/png" else "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/SukiLog")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        } else {
            val folder = File(Environment.getExternalStoragePublicDirectory(directory), "SukiLog").apply { mkdirs() }
            put(MediaStore.MediaColumns.DATA, File(folder, displayName).absolutePath)
        }
    }
    val resolver = context.contentResolver
    runCatching {
        val uri = resolver.insert(volume, values) ?: return@runCatching null
        try {
            val output = resolver.openOutputStream(uri) ?: error("MediaStore did not return a stream")
            val written = output.use { destination ->
                when (request) {
                    is GalleryWrite.Clip -> request.file.inputStream().use { it.copyTo(destination) > 0L }
                    is GalleryWrite.Photo -> request.bitmap.compress(Bitmap.CompressFormat.PNG, 100, destination)
                }
            }
            if (!written) error("Empty media")
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            uri
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }.getOrNull()
}
