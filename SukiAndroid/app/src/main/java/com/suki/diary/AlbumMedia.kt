package com.suki.diary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

internal const val AlbumPhotoMaxBytes = 10 * 1024 * 1024
private const val AlbumPageSize = 60
private val ExifDateFormat = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss")

internal data class AlbumCover(val id: String, val name: String, val count: Int, val coverId: String?)
internal data class AlbumLibrary(val albums: List<AlbumCover>, val used: Int, val capacity: Int)
internal data class AlbumPhoto(val id: String, val albumId: String, val date: LocalDate, val uploadedAt: Instant)
internal data class AlbumPhotoPage(val photos: List<AlbumPhoto>, val total: Int, val page: Int)
internal data class AlbumDraft(val id: String, val file: File, val date: LocalDate)

internal val AlbumPhotoOrder = compareByDescending<AlbumPhoto> { it.date }
    .thenByDescending { it.uploadedAt }.thenByDescending { it.id }

internal class AlbumListCache {
    private data class Snapshot<T>(val value: T, val expiresAt: Long) {
        fun current(): T? = value.takeIf { SystemClock.elapsedRealtime() < expiresAt }
    }

    private var library: Snapshot<AlbumLibrary>? = null
    private val pages = LinkedHashMap<String, Snapshot<AlbumPhotoPage>>(4, .75f, true)

    fun library() = library?.current()
    fun photos(album: String) = pages[album]?.current()

    fun storeLibrary(value: AlbumLibrary) {
        library = snapshot(value)
    }

    fun storePhotos(album: String, value: AlbumPhotoPage) {
        pages[album] = snapshot(value)
        if (pages.size > 3) pages.remove(pages.keys.first())
    }

    fun invalidate(album: String? = null) {
        library = null
        if (album != null) pages.remove(album)
    }

    fun clear() {
        invalidate()
        pages.clear()
    }

    private fun <T> snapshot(value: T) = Snapshot(value, SystemClock.elapsedRealtime() + 30_000L)
}

internal class AlbumApi(private val cloud: CloudDiary) {
    private val imageScope = checkNotNull(cloud.albumCacheScope)

    fun cachedLibrary() = imageScope.lists.library()
    fun cachedPhotos(album: String) = imageScope.lists.photos(album)
    fun cachePhotos(album: String, value: AlbumPhotoPage) = imageScope.lists.storePhotos(album, value)
    fun clearLists() = imageScope.lists.clear()

    suspend fun library(): AlbumLibrary {
        val value = json("/albums") as JSONObject
        return AlbumLibrary(value.getJSONArray("albums").objects().map(::cover),
            value.getInt("used"), value.getInt("capacity")).also(imageScope.lists::storeLibrary)
    }

    suspend fun create(name: String): AlbumCover =
        cover(json("/albums", "POST", JSONObject().put("name", name)) as JSONObject)
            .also { imageScope.lists.invalidate() }

    suspend fun rename(id: String, name: String) {
        json("/albums/$id", "PUT", JSONObject().put("name", name))
        imageScope.lists.invalidate()
    }

    suspend fun photos(album: String, page: Int): AlbumPhotoPage {
        val value = json("/albums/$album/photos?page=$page&size=$AlbumPageSize") as JSONObject
        val photos = value.getJSONArray("rows").objects().map {
            AlbumPhoto(it.getString("id"), album, LocalDate.parse(it.getString("captureDate")),
                Instant.parse(it.getString("uploadedAt")))
        }
        return AlbumPhotoPage(photos, value.getInt("total"), page)
    }

    suspend fun refreshPhotos(album: String, loadedPages: Int, previousTail: AlbumPhoto?): AlbumPhotoPage {
        var result = photos(album, 1)
        val refreshed = result.photos.toMutableList()
        while (result.photos.isNotEmpty() && result.page * AlbumPageSize < result.total) {
            // New photos can move the previous last item to a later page.
            val reachedTail = previousTail == null || AlbumPhotoOrder.compare(result.photos.last(), previousTail) >= 0
            if (result.page >= loadedPages && reachedTail) break
            result = photos(album, result.page + 1)
            refreshed.addAll(result.photos)
        }
        return result.copy(photos = refreshed.distinctBy { it.id }.sortedWith(AlbumPhotoOrder))
    }

    fun memoryPhoto(album: String, id: String, thumbnail: Boolean) =
        cloud.albumImages.peek(imageKey(album, id, thumbnail))

    suspend fun cachedThumbnail(album: String, id: String) =
        cachedPhoto(album, id, thumbnail = true)

    suspend fun cachedPhoto(album: String, id: String, thumbnail: Boolean) =
        cloud.albumImages.cached(imageKey(album, id, thumbnail))

    suspend fun photo(album: String, id: String, thumbnail: Boolean): Bitmap =
        cloud.albumImages.load(imageKey(album, id, thumbnail)) { file ->
            withContext(Dispatchers.Main.immediate) {
                ensureScope()
                cloud.withAlbumSession { MediaApi.downloadAlbumPhoto(it, path(album, id), thumbnail, file) }
            }
        }

    suspend fun upload(album: String, draft: AlbumDraft, date: LocalDate, progress: (Int) -> Unit) {
        ensureScope()
        cloud.withAlbumSession { MediaApi.uploadAlbumPhoto(it, path(album, draft.id), date, draft.file, progress) }
        ensureScope()
        imageScope.lists.invalidate(album)
    }

    suspend fun delete(album: String, id: String) {
        try {
            json(path(album, id), "DELETE")
        } catch (failure: MediaRequestException) {
            if (failure.status != 404) throw failure
        }
        imageScope.lists.invalidate(album)
        forgetPhoto(album, id)
    }

    suspend fun forgetPhoto(album: String, id: String) {
        cloud.albumImages.remove(imageKey(album, id, true))
        cloud.albumImages.remove(imageKey(album, id, false))
    }

    private suspend fun json(path: String, method: String = "GET", body: JSONObject? = null): Any? {
        ensureScope()
        return cloud.withAlbumSession { MediaApi.appJson(it, path, method, body) }.also { ensureScope() }
    }

    private fun ensureScope() {
        if (cloud.albumCacheScope !== imageScope) throw CancellationException("相册会话已切换")
    }

    private fun path(album: String, id: String) = "/albums/$album/photos/$id"

    private fun imageKey(album: String, id: String, thumbnail: Boolean) =
        AlbumImageCache.Key(imageScope, storageKey("$album:$id"),
            if (thumbnail) AlbumImageCache.Variant.Thumbnail else AlbumImageCache.Variant.Original)

    private fun cover(value: JSONObject) = AlbumCover(value.getString("id"), value.getString("name"),
        value.getInt("photoCount"), value.optString("coverId").takeUnless { value.isNull("coverId") })

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
}

internal fun stageAlbumPhoto(context: Context, uri: Uri, today: LocalDate): AlbumDraft {
    val exif = readImageExif(context, uri)
    val date = sequenceOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_DATETIME)
        .mapNotNull { tag -> exif?.getAttribute(tag) }
        .mapNotNull { text -> runCatching { LocalDateTime.parse(text, ExifDateFormat).toLocalDate() }.getOrNull() }
        .filter { it.year in 1000..9999 }
        .firstOrNull() ?: today

    val id = UUID.randomUUID().toString()
    val dir = File(context.cacheDir, "album-drafts").apply { mkdirs() }
    val file = File(dir, "$id.jpg")
    val image = decodeSelectedPhoto(context, uri, maxSide = 3500, maxPixels = 12_000_000, exif = exif)
    var complete = false
    try {
        for (quality in listOf(90, 78, 60, 40)) {
            val encoded = file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            if (encoded && file.length() in 1..AlbumPhotoMaxBytes.toLong()) {
                complete = true
                return AlbumDraft(id, file, date)
            }
        }
        throw IOException("照片无法压缩到 10 MB 以内")
    } finally {
        image.recycle()
        if (!complete) file.delete()
    }
}

internal fun decodeAlbumImage(file: File, thumbnail: Boolean): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val maxSide = if (thumbnail) 480 else 2048
    return BitmapFactory.decodeFile(file.path, sampledPhotoOptions(bounds, maxSide))
        ?: throw IOException("照片无法解码")
}

internal fun localAlbumThumbnail(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    return BitmapFactory.decodeFile(file.path, sampledPhotoOptions(bounds, 360))
}
