package com.suki.diary

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Session-scoped JPEG files and a bounded cache of decoded images. */
internal class AlbumImageCache(private val directory: File) {
    class Scope(val id: String) {
        val lists = AlbumListCache()
    }

    enum class Variant(val folder: String, val lifetime: Long, val capacity: Long) {
        Thumbnail("jpeg-480-v1", 24 * Hour, 64 * Megabyte),
        Original("original", 6 * Hour, 32 * Megabyte),
    }

    data class Key(val scope: Scope, val photo: String, val variant: Variant)
    private data class Entry(val bitmap: Bitmap, val expiresAt: Long)
    private class Read(val key: Key)

    private val memory = object : LruCache<Key, Entry>((24 * Megabyte).toInt()) {
        override fun sizeOf(key: Key, value: Entry) = value.bitmap.allocationByteCount
    }
    private var scope: Scope? = null
    private val activeReads = mutableMapOf<Key, Read>()
    private val pendingPurges = mutableSetOf<String>()
    private val fileLock = Mutex()
    private val imageLocks = List(64) { Mutex() }
    private val thumbnailDownloads = Semaphore(3)
    private val detailDownloads = Semaphore(1)

    @Synchronized
    fun activate(id: String?): Scope? {
        if (scope?.id == id) return scope
        scope?.id?.let(pendingPurges::add)
        memory.evictAll()
        activeReads.clear()
        scope = id?.let(::Scope)
        return scope
    }

    @Synchronized
    fun peek(key: Key): Bitmap? {
        if (scope !== key.scope) return null
        val entry = memory.get(key) ?: return null
        if (entry.expiresAt > System.currentTimeMillis()) return entry.bitmap
        memory.remove(key)
        return null
    }

    suspend fun cached(key: Key): Bitmap? = peek(key) ?: withRead(key) { request ->
        peek(key) ?: readJpeg(request)
    }

    suspend fun load(key: Key, download: suspend (File) -> Unit): Bitmap = peek(key) ?: withRead(key) { request ->
        peek(key) ?: readJpeg(request) ?: downloadJpeg(request, download)
    }

    private suspend fun downloadJpeg(request: Read, download: suspend (File) -> Unit): Bitmap {
        val key = request.key
        val slots = if (key.variant == Variant.Thumbnail) thumbnailDownloads else detailDownloads
        return slots.withPermit {
            // Staging stays outside the scope folder so purging it cannot race an atomic rename.
            directory.mkdirs()
            val temp = File.createTempFile("album-", ".part", directory)
            try {
                ensureCurrent(request)
                download(temp)
                currentCoroutineContext().ensureActive()
                ensureCurrent(request)
                val bitmap = decodeAlbumImage(temp, key.variant == Variant.Thumbnail)
                fileLock.withLock {
                    purgeScopes()
                    currentCoroutineContext().ensureActive()
                    val savedAt = System.currentTimeMillis()
                    synchronized(this) {
                        ensureCurrent(request)
                        val file = jpeg(key)
                        file.parentFile?.mkdirs()
                        if (temp.renameTo(file)) file.setLastModified(savedAt)
                        memory.put(key, Entry(bitmap, savedAt + key.variant.lifetime))
                    }
                    pruneFiles(key.scope.id, savedAt)
                }
                bitmap
            } finally {
                temp.delete()
            }
        }
    }

    suspend fun remove(key: Key) = withContext(Dispatchers.IO) {
        fileLock.withLock {
            synchronized(this@AlbumImageCache) {
                if (scope === key.scope) {
                    activeReads.remove(key)
                    memory.remove(key)
                    jpeg(key).delete()
                }
            }
        }
    }

    suspend fun prune() = withContext(Dispatchers.IO) {
        fileLock.withLock {
            purgeScopes()
            val active = synchronized(this@AlbumImageCache) { scope?.id }
            val now = System.currentTimeMillis()
            directory.listFiles().orEmpty().forEach { file ->
                when {
                    file.isDirectory && active != null && file.name != active -> file.deleteRecursively()
                    file.isFile && file.extension == "jpg" -> file.delete() // Legacy flat layout.
                    file.isFile && file.extension == "part" && now - file.lastModified() >= Hour -> file.delete()
                }
            }
            if (active != null) {
                val imageFolders = Variant.entries.map { it.folder }
                File(directory, active).listFiles().orEmpty()
                    .filter { it.isDirectory && it.name !in imageFolders }
                    .forEach { it.deleteRecursively() }
                pruneFiles(active, now)
            }
        }
    }

    private suspend fun readJpeg(request: Read): Bitmap? {
        val key = request.key
        val file = jpeg(key)
        val expiresAt = fileLock.withLock {
            purgeScopes()
            ensureCurrent(request)
            if (!file.isFile) return null
            val expiresAt = file.lastModified() + key.variant.lifetime
            if (expiresAt <= System.currentTimeMillis()) {
                file.delete()
                return null
            }
            expiresAt
        }
        val bitmap = try {
            decodeAlbumImage(file, key.variant == Variant.Thumbnail)
        } catch (_: IOException) {
            fileLock.withLock {
                synchronized(this@AlbumImageCache) {
                    ensureCurrent(request)
                    file.delete()
                }
            }
            return null
        }
        return synchronized(this) {
            ensureCurrent(request)
            if (expiresAt <= System.currentTimeMillis()) null
            else bitmap.also { memory.put(key, Entry(it, expiresAt)) }
        }
    }

    private suspend fun <T> withRead(key: Key, load: suspend (Read) -> T): T = withContext(Dispatchers.IO) {
        imageLock(key).withLock {
            val read = synchronized(this@AlbumImageCache) {
                if (scope !== key.scope) throw CancellationException("相册会话已切换")
                Read(key).also { activeReads[key] = it }
            }
            try {
                load(read)
            } finally {
                synchronized(this@AlbumImageCache) { activeReads.remove(key, read) }
            }
        }
    }

    @Synchronized
    private fun ensureCurrent(request: Read) {
        if (activeReads[request.key] !== request) throw CancellationException("相册图片请求已失效")
    }

    // Called under fileLock before accessing a scope folder, including a rapid login to the same account.
    private fun purgeScopes() {
        val ids = synchronized(this) { pendingPurges.toList().also { pendingPurges.clear() } }
        ids.forEach { File(directory, it).deleteRecursively() }
    }

    private fun pruneFiles(scopeId: String, now: Long) {
        val folder = File(directory, scopeId)
        val remaining = Variant.entries.flatMap { variant ->
            val files = File(folder, variant.folder).listFiles().orEmpty().filter { file ->
                file.extension == "jpg" && (now - file.lastModified() < variant.lifetime || !file.delete())
            }.sortedBy(File::lastModified)
            var bytes = files.sumOf(File::length)
            files.filter { file ->
                if (bytes <= variant.capacity) true
                else {
                    val length = file.length()
                    val removed = file.delete()
                    if (removed) bytes -= length
                    !removed
                }
            }
        }.sortedBy(File::lastModified)
        var count = remaining.size
        for (file in remaining) {
            if (count <= MaxDiskFiles) break
            if (file.delete()) count--
        }
    }

    private fun jpeg(key: Key) = File(File(File(directory, key.scope.id), key.variant.folder), "${key.photo}.jpg")
    private fun imageLock(key: Key) = imageLocks[(key.hashCode() and Int.MAX_VALUE) % imageLocks.size]

    private companion object {
        const val Hour = 60 * 60 * 1000L
        const val Megabyte = 1024 * 1024L
        const val MaxDiskFiles = 600
    }
}
