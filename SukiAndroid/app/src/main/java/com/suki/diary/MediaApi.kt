package com.suki.diary

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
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
        }
    }

    suspend fun upload(connection: MediaConnection, file: File) = withContext(Dispatchers.IO) {
        val path = videoPath(file)
        val length = file.length()
        if (!file.isFile || length < 16) throw MediaRequestException("本机原片不存在")
        if (length > MaxVideoBytes) throw MediaRequestException("视频不能超过 24 MiB")
        request(connection, path, "PUT", "/api/v1/media") { http ->
            http.doOutput = true
            http.setRequestProperty("Content-Type", VideoType)
            http.setFixedLengthStreamingMode(length)
            http.outputStream.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            }
            checkStatus(http)
            val receipt = http.inputStream.use(::readJson)
            if (receipt.optString("id") != file.nameWithoutExtension || receipt.optLong("size") != length ||
                receipt.optString("contentType") != VideoType
            ) throw MediaRequestException("上传回执无效")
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
            request(connection, "${videoPath(video)}/thumbnail", "PUT", "/api/v1/media") { http ->
                http.doOutput = true
                http.setRequestProperty("Content-Type", "image/jpeg")
                http.setFixedLengthStreamingMode(bytes.size)
                http.outputStream.use { it.write(bytes) }
                checkStatus(http)
            }
        } finally {
            if (thumbnail !== frame) thumbnail.recycle()
            frame.recycle()
        }
    }

    suspend fun download(connection: MediaConnection, file: File) = withContext(Dispatchers.IO) {
        val path = videoPath(file)
        request(connection, path, "GET", "/api/v1/media") { http ->
            http.setRequestProperty("Accept", VideoType)
            checkStatus(http)
            val length = http.getHeaderFieldLong("Content-Length", -1L)
            if (http.contentType?.substringBefore(';') != VideoType || length !in 16L..MaxVideoBytes) {
                throw MediaRequestException("下载响应不是有效 MP4")
            }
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

    private fun videoPath(file: File): String {
        val id = file.nameWithoutExtension
        if (file.extension != "mp4" || !ClipId.matches(id)) throw MediaRequestException("视频文件名无效")
        return "/videos/$id"
    }

    suspend fun appJson(connection: MediaConnection, path: String, method: String = "GET", body: JSONObject? = null): Any? =
        withContext(Dispatchers.IO) {
            request(connection, path, method, "/api/v1") { http ->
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

    private fun copyLimited(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return total
            total += count
            if (total > limit) throw MediaRequestException("响应超出规定大小")
            output.write(buffer, 0, count)
        }
    }
}
