package com.suki.diary

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface GalleryWrite {
    data class Clip(val file: File, val temporary: Boolean = false) : GalleryWrite
}

suspend fun writeToGallery(context: Context, request: GalleryWrite): Uri? = withContext(Dispatchers.IO) {
    val clip = request as? GalleryWrite.Clip ?: return@withContext null
    val displayName = "SukiLog-${System.currentTimeMillis()}.mp4"
    val directory = Environment.DIRECTORY_MOVIES
    val volume = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    @Suppress("DEPRECATION")
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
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
                clip.file.inputStream().use { it.copyTo(destination) > 0L }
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
