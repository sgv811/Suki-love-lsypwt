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

internal const val ProfileAvatarSize = 512
private const val ThumbnailSize = 128
private const val AvatarLimit = 512 * 1024
private const val ThumbnailLimit = 64 * 1024

internal class UserAvatars(
    private val directory: File,
    private val versions: suspend (Scope) -> JSONObject,
    private val download: suspend (Scope, Long, Long, Boolean) -> ByteArray,
    private val upload: suspend (Scope, ByteArray) -> JSONObject,
) {
    internal class Scope(val id: String, val userId: Long) {
        internal var normal by mutableStateOf<AvatarImage?>(null)
        internal var ownThumb by mutableStateOf<AvatarImage?>(null)
        internal var partnerThumb by mutableStateOf<AvatarImage?>(null)
        var uploading by mutableStateOf(false)
            internal set
        internal var normalLoaded = false
        internal var thumbsLoaded = false

        val profileImage: Bitmap? get() = normal?.bitmap
        val myThumbnail: Bitmap? get() = ownThumb?.bitmap
        val partnerThumbnail: Bitmap? get() = partnerThumb?.bitmap
        fun thumbnail(user: Long): Bitmap? = if (user == userId) myThumbnail
            else partnerThumb?.takeIf { it.userId == user }?.bitmap
    }

    internal data class AvatarImage(val userId: Long, val revision: Long, val bitmap: Bitmap)
    private enum class FileSlot(val nameOnDisk: String, val thumbnail: Boolean) {
        Normal("normal", false), Own("self-thumb", true), Partner("partner-thumb", true),
    }

    var scope by mutableStateOf<Scope?>(null)
        private set
    private val lock = Mutex()

    fun bind(id: String?, userId: Long?) {
        if (scope?.id != id) scope = if (id == null || userId == null) null else Scope(id, userId)
    }

    suspend fun load(owner: Scope, profile: Boolean) = lock.withLock { loadLocked(owner, profile) }

    suspend fun refresh(owner: Scope, profile: Boolean) = lock.withLock {
        loadLocked(owner, profile)
        if (owner !== scope) return@withLock
        val remote = versions(owner)
        if (owner !== scope) return@withLock
        val self = remote.getJSONObject("self")
        if (self.getLong("userId") != owner.userId) throw IOException("登录账号已切换")
        if (profile) {
            refreshImage(owner, self, FileSlot.Normal)
        } else {
            val partner = remote.optJSONObject("partner")
            if (owner.partnerThumb?.let { it.userId != partner?.optLong("userId") } == true) {
                owner.partnerThumb = null
                withContext(Dispatchers.IO) { cacheFile(owner, FileSlot.Partner).delete() }
            }
            var failure: Exception? = null
            val thumbnails = listOf<Pair<FileSlot, JSONObject?>>(FileSlot.Own to self, FileSlot.Partner to partner)
            for ((slot, version) in thumbnails) {
                try {
                    refreshImage(owner, version, slot)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = failure ?: error
                }
            }
            failure?.let { throw it }
        }
    }

    suspend fun update(owner: Scope, crop: Bitmap): Boolean {
        if (owner !== scope || owner.uploading) {
            crop.recycle()
            return false
        }
        owner.uploading = true
        try {
            val bytes = withContext(Dispatchers.Default) { jpeg(crop) }
            return lock.withLock {
                if (owner !== scope) return@withLock false
                val entry = upload(owner, bytes)
                if (owner !== scope) return@withLock false
                val revision = entry.getLong("revision")
                val image = store(owner, FileSlot.Normal, owner.userId, revision, bytes)
                if (owner !== scope) return@withLock false
                owner.normal = image
                owner.normalLoaded = true
                true
            }
        } finally {
            owner.uploading = false
            crop.recycle()
        }
    }

    private suspend fun loadLocked(owner: Scope, profile: Boolean) {
        if (owner !== scope) return
        if (profile && !owner.normalLoaded) {
            val image = withContext(Dispatchers.IO) { read(owner, FileSlot.Normal) }
            if (owner === scope) {
                owner.normal = image?.takeIf { it.userId == owner.userId }
                owner.normalLoaded = true
            }
        } else if (!profile && !owner.thumbsLoaded) {
            val cached = withContext(Dispatchers.IO) { read(owner, FileSlot.Own) to read(owner, FileSlot.Partner) }
            if (owner === scope) {
                owner.ownThumb = cached.first?.takeIf { it.userId == owner.userId }
                owner.partnerThumb = cached.second?.takeIf { it.userId != owner.userId }
                owner.thumbsLoaded = true
            }
        }
    }

    private suspend fun refreshImage(owner: Scope, metadata: JSONObject?, slot: FileSlot) {
        if (owner !== scope) return
        val previous = when (slot) {
            FileSlot.Normal -> owner.normal
            FileSlot.Own -> owner.ownThumb
            FileSlot.Partner -> owner.partnerThumb
        }
        val user = metadata?.getLong("userId") ?: 0L
        val revision = metadata?.getLong("revision") ?: 0L
        if (previous == null && revision == 0L) return
        if (previous != null && user == previous.userId && revision == previous.revision) return
        val image = if (revision > 0L) {
            val bytes = download(owner, user, revision, slot.thumbnail)
            if (owner !== scope) return
            store(owner, slot, user, revision, bytes)
        } else {
            withContext(Dispatchers.IO) { cacheFile(owner, slot).delete() }
            null
        }
        if (owner !== scope) return
        when (slot) {
            FileSlot.Normal -> owner.normal = image
            FileSlot.Own -> owner.ownThumb = image
            FileSlot.Partner -> owner.partnerThumb = image
        }
    }

    private fun cacheFile(owner: Scope, slot: FileSlot) =
        AtomicFile(File(File(directory, owner.id), slot.nameOnDisk))

    private fun read(owner: Scope, slot: FileSlot): AvatarImage? = runCatching {
        DataInputStream(cacheFile(owner, slot).openRead()).use { input ->
            val user = input.readLong()
            val revision = input.readLong()
            val size = input.readInt()
            val limit = if (slot.thumbnail) ThumbnailLimit else AvatarLimit
            if (user <= 0 || revision <= 0 || size !in 1..limit) throw IOException("头像缓存无效")
            AvatarImage(user, revision, decode(ByteArray(size).also { input.readFully(it) }, slot))
        }
    }.getOrNull()

    private suspend fun store(
        owner: Scope, slot: FileSlot, user: Long, revision: Long, bytes: ByteArray,
    ): AvatarImage = withContext(Dispatchers.IO) {
        val image = decode(bytes, slot)
        val file = cacheFile(owner, slot)
        val stream = file.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.writeLong(user)
            output.writeLong(revision)
            output.writeInt(bytes.size)
            output.write(bytes)
            output.flush()
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        AvatarImage(user, revision, image)
    }

    private fun decode(bytes: ByteArray, slot: FileSlot): Bitmap {
        val side = if (slot.thumbnail) ThumbnailSize else ProfileAvatarSize
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth != side || bounds.outHeight != side) throw IOException("头像尺寸无效")
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException("头像无法读取")
    }

    private fun jpeg(crop: Bitmap): ByteArray {
        val opaque = Bitmap.createBitmap(ProfileAvatarSize, ProfileAvatarSize, Bitmap.Config.ARGB_8888)
        try {
            opaque.eraseColor(Color.WHITE)
            Canvas(opaque).drawBitmap(crop, 0f, 0f, null)
            val output = ByteArrayOutputStream()
            if (!opaque.compress(Bitmap.CompressFormat.JPEG, 88, output) || output.size() > AvatarLimit) {
                throw IOException("无法保存头像，请重新选择图片")
            }
            return output.toByteArray()
        } finally {
            opaque.recycle()
        }
    }
}
