package com.suki.diary

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal const val MaxSharedBackgroundBytes = 2 * 1024 * 1024
private const val MaxBackgroundSide = 2048

internal enum class SharedBackgroundTarget(val path: String) { Home("home"), Space("space") }

internal data class SharedBackground(val revision: Long, val image: Bitmap?)

internal class SharedBackgrounds(
    private val directory: File,
    private val manifest: suspend (String, String?) -> Pair<String?, JSONObject>?,
    private val download: suspend (String, SharedBackgroundTarget, Long) -> ByteArray,
    private val save: suspend (String, SharedBackgroundTarget, Long, ByteArray?) -> JSONObject,
) {
    internal class Scope(val id: String) {
        var loaded by mutableStateOf(false)
            internal set
        var backgrounds by mutableStateOf(emptyMap<SharedBackgroundTarget, SharedBackground>())
            internal set
        var writing by mutableStateOf<SharedBackgroundTarget?>(null)
            internal set
        internal var etag: String? = null
    }

    var scope by mutableStateOf<Scope?>(null)
        private set
    private val lock = Mutex()

    fun bind(id: String?) {
        if (scope?.id != id) scope = id?.let(::Scope)
    }

    suspend fun load(owner: Scope) = lock.withLock { loadLocked(owner) }

    suspend fun refresh(owner: Scope, priority: SharedBackgroundTarget? = null) = lock.withLock {
        refreshLocked(owner, priority)
    }

    suspend fun update(owner: Scope, target: SharedBackgroundTarget, expected: Long, crop: Bitmap?): Boolean {
        if (owner !== scope || owner.writing != null) {
            crop?.recycle()
            return false
        }
        owner.writing = target
        try {
            val image = crop?.let { withContext(Dispatchers.Default) { encode(it) } }
            return lock.withLock {
                if (owner !== scope) return@withLock false
                try {
                    val confirmed = save(owner.id, target, expected, image).getLong("revision")
                    if (owner !== scope) return@withLock false
                    owner.etag = null
                    apply(owner, target, confirmed, image)
                    owner === scope
                } catch (error: MediaRequestException) {
                    if (error.code == "BACKGROUND_VERSION_CONFLICT") {
                        owner.etag = null
                        try {
                            refreshLocked(owner, target)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // Keep the conflict message even if refreshing fails.
                        }
                    }
                    throw error
                }
            }
        } finally {
            owner.writing = null
            crop?.recycle()
        }
    }

    private suspend fun loadLocked(owner: Scope) {
        if (owner !== scope || owner.loaded) return
        val fileCache = withContext(Dispatchers.IO) {
            SharedBackgroundTarget.entries.mapNotNull { target ->
                read(owner, target)?.let { target to it }
            }.toMap()
        }
        if (owner === scope) {
            owner.backgrounds = fileCache
            owner.loaded = true
        }
    }

    private suspend fun refreshLocked(owner: Scope, priority: SharedBackgroundTarget?) {
        loadLocked(owner)
        if (owner !== scope) return
        val (etag, result) = manifest(owner.id, owner.etag) ?: return
        var failure: Exception? = null
        val targets = SharedBackgroundTarget.entries.let {
            if (priority == SharedBackgroundTarget.Space) it.asReversed() else it
        }
        for (target in targets) {
            if (owner !== scope) return
            val remote = result.getJSONObject(target.path)
            val revision = remote.getLong("revision")
            if (revision == (owner.backgrounds[target]?.revision ?: 0L)) continue
            try {
                val bytes = if (remote.getBoolean("customImage")) download(owner.id, target, revision) else null
                if (owner === scope) apply(owner, target, revision, bytes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = failure ?: error
            }
        }
        if (owner !== scope) return
        failure?.let { throw it }
        owner.etag = etag
    }

    private suspend fun apply(owner: Scope, target: SharedBackgroundTarget, revision: Long, bytes: ByteArray?) {
        val bitmap = withContext(Dispatchers.IO) {
            val decoded = bytes?.let(::decode)
            val file = cacheFile(owner, target)
            if (revision == 0L) {
                file.delete()
            } else {
                val stream = file.startWrite()
                try {
                    val out = DataOutputStream(stream)
                    out.writeLong(revision)
                    out.writeInt(bytes?.size ?: 0)
                    if (bytes != null) out.write(bytes)
                    out.flush()
                    file.finishWrite(stream)
                } catch (error: Exception) {
                    file.failWrite(stream)
                    throw error
                }
            }
            decoded
        }
        if (owner === scope) {
            owner.backgrounds = if (revision == 0L) owner.backgrounds - target
                else owner.backgrounds + (target to SharedBackground(revision, bitmap))
        }
    }

    private fun cacheFile(owner: Scope, target: SharedBackgroundTarget) =
        AtomicFile(File(File(directory, owner.id), target.path))

    private fun read(owner: Scope, target: SharedBackgroundTarget): SharedBackground? = runCatching {
        DataInputStream(cacheFile(owner, target).openRead()).use { input ->
            val revision = input.readLong()
            val size = input.readInt()
            if (revision <= 0 || size !in 0..MaxSharedBackgroundBytes) throw IOException("背景缓存无效")
            val bitmap = if (size == 0) null else decode(ByteArray(size).also { input.readFully(it) })
            SharedBackground(revision, bitmap)
        }
    }.getOrNull()

    private fun decode(bytes: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 1..MaxBackgroundSide || bounds.outHeight !in 1..MaxBackgroundSide) {
            throw IOException("背景图片尺寸无效")
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("无法读取背景图片")
    }

    private fun encode(crop: Bitmap): ByteArray {
        val opaque = if (!crop.hasAlpha()) crop else Bitmap.createBitmap(crop.width, crop.height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(255, 247, 240))
            Canvas(this).drawBitmap(crop, 0f, 0f, null)
            setHasAlpha(false)
        }
        try {
            val output = ByteArrayOutputStream()
            for (quality in listOf(88, 76, 64, 52)) {
                output.reset()
                if (!opaque.compress(Bitmap.CompressFormat.JPEG, quality, output)) break
                if (output.size() <= MaxSharedBackgroundBytes) return output.toByteArray()
            }
            throw IOException("背景图片无法压缩到 2 MiB，请重新选择")
        } finally {
            if (opaque !== crop) opaque.recycle()
        }
    }
}
