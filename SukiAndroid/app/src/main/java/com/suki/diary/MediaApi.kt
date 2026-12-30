package com.suki.diary

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Locale

const val LocalMediaServer = "http://127.0.0.1:8080"
const val HostedMediaServer = "https://love.lsypwt.xyz/"
private const val MaxVideoBytes = 24L * 1024 * 1024
private const val VideoType = "video/mp4"
private val ClipId = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

data class MediaConnection(val baseUrl: String = "", val token: String = "")
class MediaRequestException(message: String, val status: Int = 0, val code: String = "") : IOException(message)

fun normalizeMediaUrl(text: String): String? = runCatching {
    val uri = URI(text.trim()).normalize()
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    val host = uri.host?.lowercase(Locale.ROOT)
    if (scheme !in setOf("http", "https") || host == null || uri.userInfo != null ||
        uri.query != null || uri.fragment != null || uri.port !in -1..65535 || uri.port == 0
    ) return null
    val port = uri.port.takeUnless { (scheme == "http" && it == 80) || (scheme == "https" && it == 443) } ?: -1
    val authority = if (port < 0) host else "$host:$port"
    val path = uri.rawPath.orEmpty().trimEnd('/')
    if (path.split('/').any { it == ".." }) return null
    "$scheme://$authority$path"
}.getOrNull()

object MediaApi {
    suspend fun serviceIsOnline(address: String): Boolean = withContext(Dispatchers.IO) {
        try {
            request(MediaConnection(address), "/health", "GET", "/api/v1") { http ->
                http.connectTimeout = 3000
                http.readTimeout = 4000
                if (http.responseCode != 200) false else {
                    val status = http.inputStream.use(::readJson)
                    status.optString("service") == "suki-app" && status.optBoolean("online")
                }
            }
        } catch (_: IOException) {
            false
        } catch (_: org.json.JSONException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    suspend fun upload(connection: MediaConnection, file: File, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val path = videoPath(file)
        val length = file.length()
        if (!file.isFile || length < 16) throw MediaRequestException("本机原片不存在")
        if (length > MaxVideoBytes) throw MediaRequestException("视频不能超过 24 MiB")
        val job = coroutineContext[kotlinx.coroutines.Job]
        val checksum = file.inputStream().use { digest(it) { job?.ensureActive() } }
        uploadToOss(connection, path, "video", length, checksum) { http ->
            sendFile(http, file, length, job, progress)
        }
        uploadThumbnail(connection, file)
    }

    private fun uploadThumbnail(connection: MediaConnection, video: File) {
        val frame = orientedVideoFrame(video) ?: throw MediaRequestException("无法生成视频首帧缩略图")
        val width = minOf(frame.width, 320)
        val height = (frame.height * width.toFloat() / frame.width).toInt().coerceAtLeast(1)
        val thumbnail = if (frame.width == width) frame else Bitmap.createScaledBitmap(frame, width, height, true)
        try {
            val bytes = ByteArrayOutputStream().use { output ->
                thumbnail.compress(Bitmap.CompressFormat.JPEG, 62, output)
                output.toByteArray()
            }
            if (bytes.size > 128 * 1024) throw MediaRequestException("生成的首帧缩略图超过 128 KiB")
            uploadToOss(connection, videoPath(video), "thumbnail", bytes.size.toLong(),
                bytes.inputStream().use { digest(it) }) { http ->
                http.outputStream.use { it.write(bytes) }
            }
        } finally {
            if (thumbnail !== frame) thumbnail.recycle()
            frame.recycle()
        }
    }

    suspend fun download(connection: MediaConnection, file: File) = withContext(Dispatchers.IO) {
        val path = videoPath(file)
        val link = request(connection, "$path/download-url", "GET", "/api/v1/media") { http ->
            checkStatus(http)
            http.inputStream.use(::readJson).getString("url")
        }
        ossRequest(link, "GET") { http ->
            http.setRequestProperty("Accept", VideoType)
            checkOssStatus(http)
            val length = http.getHeaderFieldLong("Content-Length", -1L)
            if (http.contentType?.substringBefore(';') != VideoType || length !in 16L..MaxVideoBytes) {
                throw MediaRequestException("下载响应不是有效 MP4")
            }
            file.parentFile?.mkdirs()
            val temp = File.createTempFile("suki-", ".part", file.parentFile)
            try {
                val copied = http.inputStream.use { input ->
                    temp.outputStream().use { output -> copyLimited(input, output, length) }
                }
                if (copied != length) throw MediaRequestException("视频下载不完整")
                val prefix = ByteArray(8)
                java.io.DataInputStream(temp.inputStream()).use { it.readFully(prefix) }
                if (String(prefix, 4, 4, Charsets.US_ASCII) != "ftyp") throw MediaRequestException("视频格式不正确")
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        }
    }

    private data class UploadDigest(val sha256: String, val contentMd5: String)

    private fun digest(input: InputStream, checkCancelled: () -> Unit = {}): UploadDigest {
        val sha256 = MessageDigest.getInstance("SHA-256")
        val md5 = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(32 * 1024)
        while (true) {
            checkCancelled()
            val count = input.read(buffer)
            if (count < 0) break
            sha256.update(buffer, 0, count)
            md5.update(buffer, 0, count)
        }
        val hash = sha256.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return UploadDigest(hash, Base64.encodeToString(md5.digest(), Base64.NO_WRAP))
    }

    private fun uploadToOss(
        connection: MediaConnection,
        path: String,
        kind: String,
        size: Long,
        digest: UploadDigest,
        send: (HttpURLConnection) -> Unit
    ) {
        val endpoint = "$path/uploads/$kind"
        val upload = mediaJson(connection, endpoint, JSONObject()
            .put("size", size).put("sha256", digest.sha256).put("contentMd5", digest.contentMd5))
        if (upload.isNull("uploadId")) return
        val uploadId = upload.getString("uploadId")
        val link = upload.getJSONObject("link")
        val headers = link.getJSONObject("headers")
        ossRequest(link.getString("url"), "PUT") { http ->
            http.doOutput = true
            http.setFixedLengthStreamingMode(size)
            for (header in headers.keys()) {
                // Fixed-length mode writes the signed Content-Length.
                if (!header.equals("Content-Length", ignoreCase = true)) {
                    http.setRequestProperty(header, headers.getString(header))
                }
            }
            send(http)
            checkOssStatus(http)
        }
        val receipt = mediaJson(connection, "$endpoint/confirm", JSONObject().put("uploadId", uploadId))
        if (receipt.optString("id") != path.substringAfterLast('/') ||
            receipt.optString("contentType") != VideoType ||
            (kind == "video" && receipt.optLong("size") != size)) {
            throw MediaRequestException("上传回执无效")
        }
    }

    private fun mediaJson(connection: MediaConnection, path: String, body: JSONObject): JSONObject =
        request(connection, path, "POST", "/api/v1/media") { http ->
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            http.setFixedLengthStreamingMode(bytes.size)
            http.outputStream.use { it.write(bytes) }
            checkStatus(http)
            http.inputStream.use(::readJson)
        }

    private fun <T> ossRequest(url: String, method: String, action: (HttpURLConnection) -> T): T {
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", ignoreCase = true) ||
            uri.host == null || uri.userInfo != null || uri.fragment != null) {
            throw MediaRequestException("OSS 地址无效")
        }
        val http = uri.toURL().openConnection() as HttpURLConnection
        try {
            http.requestMethod = method
            http.instanceFollowRedirects = false
            http.connectTimeout = 6000
            http.readTimeout = 30000
            http.setRequestProperty("Accept-Encoding", "identity")
            return action(http)
        } finally {
            http.disconnect()
        }
    }

    private fun checkOssStatus(http: HttpURLConnection) {
        val status = http.responseCode
        if (status !in 200..299) throw MediaRequestException("OSS 请求失败（HTTP $status），请重试")
    }

    private fun videoPath(file: File): String {
        val id = file.nameWithoutExtension
        if (file.extension != "mp4" || !ClipId.matches(id)) throw MediaRequestException("视频文件名无效")
        return "/videos/$id"
    }

    suspend fun appJson(connection: MediaConnection, path: String, method: String = "GET", body: JSONObject? = null): Any? =
        versionedJson(connection, "/api/v1", path, method, body)

    internal suspend fun timelineJson(connection: MediaConnection, path: String, method: String, body: JSONObject?): Any? =
        versionedJson(connection, "/api/v2/sukilog", path, method, body)

    internal suspend fun backgroundManifest(connection: MediaConnection, couple: Long, etag: String?): Pair<String?, JSONObject>? =
        withContext(Dispatchers.IO) {
            request(connection, "/couple/backgrounds?coupleId=$couple", "GET", "/api/v1") { http ->
                etag?.let { http.setRequestProperty("If-None-Match", it) }
                if (http.responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) return@request null
                checkStatus(http)
                http.getHeaderField("ETag") to http.inputStream.use(::readJson)
            }
        }

    internal suspend fun backgroundImage(connection: MediaConnection, couple: Long, target: String, revision: Long): ByteArray =
        withContext(Dispatchers.IO) {
            request(connection, "/couple/backgrounds/$target/image?coupleId=$couple&revision=$revision", "GET", "/api/v1") { http ->
                http.setRequestProperty("Accept", "image/jpeg")
                checkStatus(http)
                val bytes = ByteArrayOutputStream()
                http.inputStream.use { copyLimited(it, bytes, MaxSharedBackgroundBytes.toLong()) { ensureActive() } }
                if (http.contentLengthLong >= 0 && http.contentLengthLong != bytes.size().toLong()) {
                    throw IOException("背景图片下载不完整")
                }
                bytes.toByteArray()
            }
        }

    internal suspend fun saveBackground(
        connection: MediaConnection, couple: Long, target: String, revision: Long, image: ByteArray?,
    ): JSONObject = withContext(Dispatchers.IO) {
        val method = if (image == null) "DELETE" else "PUT"
        request(connection, "/couple/backgrounds/$target?coupleId=$couple&revision=$revision", method, "/api/v1") { http ->
            if (image != null) {
                http.doOutput = true
                http.setRequestProperty("Content-Type", "image/jpeg")
                http.setFixedLengthStreamingMode(image.size)
                http.outputStream.use { it.write(image) }
            }
            checkStatus(http)
            http.inputStream.use(::readJson)
        }
    }

    internal suspend fun avatarImage(
        connection: MediaConnection, viewer: Long, user: Long, revision: Long, thumbnail: Boolean,
    ): ByteArray = withContext(Dispatchers.IO) {
        request(connection, "/avatars/$user?viewer=$viewer&revision=$revision&thumbnail=$thumbnail", "GET", "/api/v1") { http ->
            http.setRequestProperty("Accept", "image/jpeg")
            checkStatus(http)
            val output = ByteArrayOutputStream()
            val limit = if (thumbnail) 64L * 1024 else 512L * 1024
            http.inputStream.use { copyLimited(it, output, limit) { ensureActive() } }
            output.toByteArray()
        }
    }

    internal suspend fun saveAvatar(connection: MediaConnection, viewer: Long, bytes: ByteArray): JSONObject =
        withContext(Dispatchers.IO) {
            request(connection, "/avatars/me?viewer=$viewer", "PUT", "/api/v1") { http ->
                http.doOutput = true
                http.setRequestProperty("Content-Type", "image/jpeg")
                http.setFixedLengthStreamingMode(bytes.size)
                http.outputStream.use { it.write(bytes) }
                checkStatus(http)
                http.inputStream.use(::readJson)
            }
        }

    private suspend fun versionedJson(connection: MediaConnection, prefix: String, path: String, method: String, body: JSONObject?): Any? =
        withContext(Dispatchers.IO) {
            request(connection, path, method, prefix) { http ->
                if (body != null) {
                    val bytes = body.toString().toByteArray(Charsets.UTF_8)
                    http.doOutput = true
                    http.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    http.setFixedLengthStreamingMode(bytes.size)
                    http.outputStream.use { it.write(bytes) }
                }
                checkStatus(http)
                if (http.responseCode == 204 || http.responseCode == 201) null else http.inputStream.use { input ->
                    val bytes = ByteArrayOutputStream()
                    copyLimited(input, bytes, 256L * 1024)
                    try {
                        JSONTokener(bytes.toString("UTF-8")).nextValue()
                    } catch (_: org.json.JSONException) {
                        throw MediaRequestException("后端返回的内容不是 Suki App 接口响应")
                    }
                }
            }
        }

    internal suspend fun timelineCover(connection: MediaConnection, file: File): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        val path = videoPath(file)
        val link = request(connection, "$path/thumbnail-url", "GET", "/api/v1/media") { http ->
            checkStatus(http)
            http.inputStream.use(::readJson).getString("url")
        }
        ossRequest(link, "GET") { http ->
            checkStatus(http)
            http.inputStream.use { input ->
                val bytes = ByteArrayOutputStream()
                copyLimited(input, bytes, 2L * 1024 * 1024)
                val data = bytes.toByteArray()
                android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size)
            }
        }
    }

    suspend fun uploadAlbumPhoto(connection: MediaConnection, path: String, date: LocalDate, file: File,
                                 progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val length = file.length()
        if (length !in 1..AlbumPhotoMaxBytes.toLong()) throw MediaRequestException("本机照片无效或已丢失")
        request(connection, "$path?captureDate=$date", "PUT", "/api/v1") { http ->
            http.doOutput = true
            http.setRequestProperty("Content-Type", "image/jpeg")
            http.setFixedLengthStreamingMode(length)
            sendFile(http, file, length, coroutineContext[kotlinx.coroutines.Job], progress)
            checkStatus(http)
        }
    }

    private fun sendFile(http: HttpURLConnection, file: File, length: Long, job: kotlinx.coroutines.Job?, progress: (Int) -> Unit) {
        progress(0)
        file.inputStream().use { input ->
            http.outputStream.use { output ->
                val buffer = ByteArray(64 * 1024)
                var sent = 0L
                var previous = 0
                while (true) {
                    job?.ensureActive()
                    val count = input.read(buffer)
                    if (count == -1) break
                    output.write(buffer, 0, count)
                    sent += count
                    val percent = (sent * 100 / length).toInt()
                    if (previous != percent) progress(percent)
                    previous = percent
                }
            }
        }
    }

    suspend fun downloadAlbumPhoto(connection: MediaConnection, path: String, thumbnail: Boolean, file: File) =
        withContext(Dispatchers.IO) {
            val job = coroutineContext[kotlinx.coroutines.Job]
            request(connection, "$path?thumbnail=$thumbnail", "GET", "/api/v1") { http ->
                http.setRequestProperty("Accept", "image/jpeg, application/json;q=0.8")
                http.readTimeout = if (thumbnail) 8000 else 15000
                checkStatus(http)
                if (http.contentType?.substringBefore(';') != "image/jpeg") throw MediaRequestException("照片无法读取")
                val length = http.getHeaderFieldLong("Content-Length", -1L)
                val limit = AlbumPhotoMaxBytes.toLong()
                if (length > limit) throw MediaRequestException("照片超过大小限制")
                val copied = http.inputStream.use { input ->
                    file.outputStream().buffered().use { output ->
                        copyLimited(input, output, limit) { job?.ensureActive() }
                    }
                }
                if (copied == 0L || (length >= 0 && length != copied)) throw MediaRequestException("照片下载不完整")
            }
        }

    private fun <T> request(
        connection: MediaConnection, path: String, method: String, prefix: String,
        action: (HttpURLConnection) -> T,
    ): T {
        val address = normalizeMediaUrl(connection.baseUrl) ?: throw MediaRequestException("请先填写后端地址")
        val http = URI("$address$prefix$path").toURL().openConnection() as HttpURLConnection
        try {
            http.requestMethod = method
            http.instanceFollowRedirects = false
            http.connectTimeout = 6000
            http.readTimeout = 30000
            http.setRequestProperty("Accept", "application/json")
            http.setRequestProperty("Accept-Encoding", "identity")
            if (connection.token.isNotBlank()) http.setRequestProperty("Authorization", "Bearer ${connection.token}")
            return action(http)
        } finally {
            http.disconnect()
        }
    }

    private fun checkStatus(http: HttpURLConnection) {
        val status = http.responseCode
        if (status in 200..299) return
        val payload = runCatching { http.errorStream?.use(::readJson) }.getOrNull()
        val reason = when (status) {
            in 300..399 -> "地址发生跳转，请填写跳转后的后端地址"
            401, 403 -> "当前账号无法访问"
            404 -> "文件或接口不存在"
            413 -> "视频超过上传限制"
            415 -> "视频不是标准 MP4"
            502 -> "OSS 暂不可用"
            503 -> "后端暂不可用，请稍后重试"
            else -> "后端请求失败（HTTP $status）"
        }
        throw MediaRequestException(payload?.optString("message")?.takeIf { it.isNotBlank() } ?: reason, status,
            payload?.optString("code").orEmpty())
    }

    private fun readJson(input: InputStream): JSONObject {
        val buffer = ByteArrayOutputStream()
        copyLimited(input, buffer, 4096)
        return try {
            JSONObject(buffer.toString(Charsets.UTF_8.name()))
        } catch (_: org.json.JSONException) {
            throw MediaRequestException("后端返回的内容不是 Suki 文件接口响应")
        }
    }

    private fun copyLimited(input: InputStream, output: OutputStream, limit: Long, checkCancelled: () -> Unit = {}): Long {
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            checkCancelled()
            val count = input.read(buffer)
            if (count == -1) return total
            total += count
            if (total > limit) throw MediaRequestException("响应超出规定大小")
            output.write(buffer, 0, count)
        }
    }
}
