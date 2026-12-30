package com.suki.diary

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

private const val MaxApkBytes = 128L * 1024 * 1024
private const val ManifestBytes = 32 * 1024
private val DownloadPath = Regex("/api/v1/app-updates/[0-9a-f-]{36}/apk")
private val FileDigest = Regex("[0-9a-f]{64}")

class AppUpdateFileProvider : FileProvider()

internal data class AppUpdateRelease(
    val versionCode: Long, val versionName: String, val packageName: String, val minSdk: Int,
    val sizeBytes: Long, val sha256: String, val notes: String, val downloadPath: String,
)

internal sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object Current : AppUpdateState
    data class Offer(val release: AppUpdateRelease, val backend: String, val error: String? = null) : AppUpdateState
    data class Downloading(val offer: Offer, val percent: Int) : AppUpdateState
    data class Paused(val offer: Offer, val percent: Int) : AppUpdateState
    data class Ready(val release: AppUpdateRelease, val file: File, val error: String? = null) : AppUpdateState
    data class Verifying(val ready: Ready) : AppUpdateState
    data class Unavailable(val message: String) : AppUpdateState
}

class AppUpdateModel(application: Application) : AndroidViewModel(application) {
    private val source = AppUpdateSource(application)
    internal val installedVersion = source.installed.versionName.orEmpty()
    private var savedDownload by mutableStateOf(source.restoreDownload())
    internal val downloaded get() = AppUpdateTransfer.state as? AppUpdateState.Ready ?: savedDownload
    private var localState by mutableStateOf<AppUpdateState>(savedDownload ?: AppUpdateState.Idle)
    internal val state get() = AppUpdateTransfer.state ?: localState
    private var operation: Job? = null
    private var checkingBackend: String? = null

    internal fun check(address: String) {
        if (AppUpdateTransfer.state is AppUpdateState.Downloading) return
        savedDownload = downloaded
        AppUpdateTransfer.state = null
        val backend = normalizeMediaUrl(address)
        if (operation?.isActive == true) {
            if (state != AppUpdateState.Checking || checkingBackend == backend) return
            operation?.cancel()
        }
        checkingBackend = backend
        localState = AppUpdateState.Checking
        val startedAt = SystemClock.elapsedRealtime()
        operation = viewModelScope.launch {
            val result = try {
                if (backend == null) {
                    AppUpdateState.Unavailable("请先在设置中填写有效的后端地址。")
                } else {
                    val release = source.latest(backend)
                    when {
                        release == null || release.versionCode <= source.versionCode -> AppUpdateState.Current
                        release.minSdk > Build.VERSION.SDK_INT ->
                            AppUpdateState.Unavailable("此版本需要 Android API ${release.minSdk} 或更高版本。")
                        else -> source.cached(release)?.let { AppUpdateState.Ready(release, it) }
                            ?: AppUpdateState.Offer(release, backend).let { offer ->
                                if (source.partialBytes(release) > 0) AppUpdateState.Paused(offer, source.partialPercent(release))
                                else offer
                            }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                AppUpdateState.Unavailable(error.updateMessage("无法检查更新，请稍后重试。"))
            }
            delay((320 - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(0))
            currentCoroutineContext().ensureActive()
            if (result is AppUpdateState.Ready) savedDownload = result
            localState = result
        }
    }

    internal fun download(offer: AppUpdateState.Offer, address: String) {
        if (operation?.isActive == true || AppUpdateTransfer.state is AppUpdateState.Downloading) return
        if (normalizeMediaUrl(address) != offer.backend) {
            check(address)
            return
        }
        val context = getApplication<Application>()
        AppUpdateTransfer.state = AppUpdateState.Downloading(offer, source.partialPercent(offer.release))
        try {
            ContextCompat.startForegroundService(context, Intent(context, AppUpdateDownloadService::class.java))
        } catch (_: IllegalStateException) {
            AppUpdateTransfer.state = AppUpdateState.Paused(offer.copy(error = "暂时无法启动下载，请重试。"), source.partialPercent(offer.release))
        } catch (_: SecurityException) {
            AppUpdateTransfer.state = AppUpdateState.Paused(offer.copy(error = "系统未允许启动后台下载。"), source.partialPercent(offer.release))
        }
    }

    internal fun pauseDownload() {
        val context = getApplication<Application>()
        if (state is AppUpdateState.Downloading) {
            context.startService(Intent(context, AppUpdateDownloadService::class.java).setAction(AppUpdateDownloadService.PAUSE))
        }
    }

    internal fun installError(message: String) {
        (state as? AppUpdateState.Ready)?.let {
            AppUpdateTransfer.state = null
            localState = it.copy(error = message)
        }
    }

    internal fun openDownload() {
        if (operation?.isActive != true) downloaded?.let { localState = it }
    }

    internal fun prepareInstall(openInstaller: (Uri) -> Unit) {
        val ready = state as? AppUpdateState.Ready ?: return
        if (operation?.isActive == true) return
        savedDownload = ready
        AppUpdateTransfer.state = null
        localState = AppUpdateState.Verifying(ready)
        operation = viewModelScope.launch {
            try {
                val uri = source.installUri(ready.release, ready.file)
                localState = ready.copy(error = null)
                openInstaller(uri)
            } catch (cancelled: CancellationException) {
                localState = ready
                throw cancelled
            } catch (error: Exception) {
                savedDownload = null
                localState = AppUpdateState.Unavailable(error.updateMessage("无法准备安装，请重新检查并下载。"))
            }
        }
    }
}

private class UpdateFailure(message: String) : IOException(message)
internal fun Exception.updateMessage(fallback: String) = (this as? UpdateFailure)?.message ?: fallback

@Suppress("DEPRECATION")
internal class AppUpdateSource(private val context: Context) {
    private val packageManager = context.packageManager
    private val signingFlags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val installed: PackageInfo = packageManager.getPackageInfo(context.packageName, signingFlags)
    val versionCode = PackageInfoCompat.getLongVersionCode(installed)
    private val directory = File(context.filesDir, "app-updates")
    private val receipts = context.getSharedPreferences("app-updates", Context.MODE_PRIVATE)

    fun restoreDownload(): AppUpdateState.Ready? = runCatching {
        val record = receipts.getString("download", null) ?: return null
        val release = parse(JSONObject(record))
        val file = target(release)
        if (release.versionCode <= versionCode || release.minSdk > Build.VERSION.SDK_INT || file.length() != release.sizeBytes) return null
        AppUpdateState.Ready(release, file)
    }.getOrNull()

    suspend fun latest(backend: String): AppUpdateRelease? = withContext(Dispatchers.IO) {
        request(URI("$backend/api/v1/app-updates/latest"), allowHttp = true) { http ->
            when (http.responseCode) {
                204 -> null
                200 -> http.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > ManifestBytes) throw UpdateFailure("更新信息超出大小限制。")
                        output.write(buffer, 0, count)
                    }
                    parse(JSONObject(output.toString("UTF-8")))
                }
                else -> throw UpdateFailure("无法获取更新信息，请稍后重试。")
            }
        }
    }

    suspend fun cached(release: AppUpdateRelease): File? = withContext(Dispatchers.IO) {
        val apk = target(release)
        if (!apk.isFile) return@withContext null
        try {
            verifyFile(release, apk)
            rememberDownload(release)
            apk
        } catch (_: UpdateFailure) {
            apk.delete()
            null
        }
    }

    suspend fun download(backend: String, release: AppUpdateRelease, onProgress: suspend (Int) -> Unit): File = withContext(Dispatchers.IO) {
        validate(release)
        if (!directory.isDirectory && !directory.mkdirs()) throw UpdateFailure("无法建立更新文件目录。")
        val downloadUri = URI(backend + release.downloadPath)
        val temporary = partial(release)
        if (temporary.length() > release.sizeBytes) temporary.delete()
        val offset = temporary.length()
        if (offset < release.sizeBytes) {
            readApk(downloadUri, offset) { http ->
                val append = http.responseCode == 206
                val start = if (append) offset else 0L
                val expectedRange = "bytes $start-${release.sizeBytes - 1}/${release.sizeBytes}"
                if (append && http.getHeaderField("Content-Range") != expectedRange) {
                    throw UpdateFailure("服务器返回的续传范围不符。")
                }
                val declaredLength = http.getHeaderFieldLong("Content-Length", -1)
                if (declaredLength >= 0 && declaredLength != release.sizeBytes - start) throw UpdateFailure("更新包大小与发布记录不符。")
                var bytes = start
                var progress = -1
                currentCoroutineContext().ensureActive()
                http.inputStream.use { input ->
                    FileOutputStream(temporary, append).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val length = input.read(buffer)
                            if (length < 0) break
                            currentCoroutineContext().ensureActive()
                            bytes += length
                            if (bytes > release.sizeBytes) throw UpdateFailure("更新包大小与发布记录不符。")
                            output.write(buffer, 0, length)
                            val percent = (bytes * 100 / release.sizeBytes).toInt().coerceAtMost(99)
                            if (percent != progress) {
                                progress = percent
                                withContext(Dispatchers.Main.immediate) { onProgress(percent) }
                            }
                        }
                    }
                }
            }
        }
        if (temporary.length() != release.sizeBytes) throw UpdateFailure("下载中断，已保留下载进度。")
        try {
            verifyContents(release, temporary)
        } catch (error: UpdateFailure) {
            temporary.delete()
            throw error
        }
        currentCoroutineContext().ensureActive()
        val finished = target(release)
        Files.move(temporary.toPath(), finished.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        directory.listFiles()?.filter { it != finished && (it.extension == "apk" || it.extension == "part") }?.forEach { it.delete() }
        rememberDownload(release)
        finished
    }

    suspend fun installUri(release: AppUpdateRelease, file: File): Uri = withContext(Dispatchers.IO) {
        verifyFile(release, file)
        FileProvider.getUriForFile(context, "${context.packageName}.app-updates", file)
    }

    private fun validate(release: AppUpdateRelease) {
        if (release.packageName != context.packageName || release.versionCode <= 0 || release.minSdk <= 0 ||
            release.versionName.isBlank() || release.sizeBytes !in 1..MaxApkBytes ||
            !FileDigest.matches(release.sha256) || !DownloadPath.matches(release.downloadPath)
        ) throw UpdateFailure("服务器返回的版本信息无效。")
    }

    private fun parse(json: JSONObject) = AppUpdateRelease(
        json.getLong("versionCode"), json.getString("versionName"), json.getString("packageName"),
        json.getInt("minSdk"), json.getLong("sizeBytes"), json.getString("sha256"),
        json.getString("notes"), json.getString("downloadPath"),
    ).also(::validate)

    private fun rememberDownload(release: AppUpdateRelease) {
        val record = JSONObject().put("versionCode", release.versionCode).put("versionName", release.versionName)
            .put("packageName", release.packageName).put("minSdk", release.minSdk).put("sizeBytes", release.sizeBytes)
            .put("sha256", release.sha256).put("notes", release.notes).put("downloadPath", release.downloadPath)
        receipts.edit().putString("download", record.toString()).commit()
    }

    private fun target(release: AppUpdateRelease) = File(directory, "suki-${release.versionCode}-${release.sha256}.apk")
    private fun partial(release: AppUpdateRelease) = File(directory, "${target(release).nameWithoutExtension}.part.apk")
    fun partialBytes(release: AppUpdateRelease) = partial(release).length().coerceAtMost(release.sizeBytes)
    fun partialPercent(release: AppUpdateRelease) = (partialBytes(release) * 100 / release.sizeBytes).toInt().coerceAtMost(99)

    private suspend fun verifyFile(release: AppUpdateRelease, file: File) {
        if (file != target(release) || !file.isFile || file.length() != release.sizeBytes) {
            throw UpdateFailure("更新包不完整，请重新下载。")
        }
        verifyContents(release, file)
    }

    private suspend fun verifyContents(release: AppUpdateRelease, file: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val length = input.read(buffer)
                if (length < 0) break
                digest.update(buffer, 0, length)
            }
        }
        checkDigest(release, file.length(), digest.digest())
        verifyPackage(release, file)
    }

    private fun checkDigest(release: AppUpdateRelease, bytes: Long, digest: ByteArray) {
        val hex = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (bytes != release.sizeBytes || hex != release.sha256) throw UpdateFailure("更新包完整性校验失败。")
    }

    private fun verifyPackage(release: AppUpdateRelease, file: File) {
        val apk = packageManager.getPackageArchiveInfo(file.absolutePath, signingFlags)
            ?: throw UpdateFailure("下载的文件不是有效的 APK。")
        if (apk.packageName != context.packageName || PackageInfoCompat.getLongVersionCode(apk) != release.versionCode ||
            release.versionCode <= versionCode || apk.versionName != release.versionName || apk.applicationInfo?.minSdkVersion != release.minSdk) {
            throw UpdateFailure("APK 的包名或版本与更新记录不符。")
        }
        val trusted = apkSigners(installed)
        if (trusted.isEmpty() || apkSigners(apk) != trusted) throw UpdateFailure("更新包签名与当前安装的 Suki 不一致。")
    }

    private fun apkSigners(info: PackageInfo) = (
        if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
    ).orEmpty().toSet()

    private suspend fun readApk(downloadUri: URI, offset: Long, read: suspend (HttpURLConnection) -> Unit) {
        val redirect = request(downloadUri, allowHttp = true, offset = offset) { http ->
            when (http.responseCode) {
                200, 206 -> {
                    read(http)
                    null
                }
                301, 302, 303, 307, 308 -> {
                    val location = http.getHeaderField("Location")
                    if (location.isNullOrBlank()) throw UpdateFailure("下载地址无效。")
                    downloadUri.resolve(location)
                }
                else -> throw UpdateFailure("下载未开始，请重新检查该版本是否仍在发布。")
            }
        } ?: return
        // Allow cleartext downloads only from the configured HTTP backend itself.
        val sameHttpOrigin = downloadUri.scheme == "http" && redirect.scheme == "http" &&
            downloadUri.host.equals(redirect.host, ignoreCase = true) && httpPort(downloadUri) == httpPort(redirect)
        request(redirect, allowHttp = sameHttpOrigin, offset = offset) { http ->
            if (http.responseCode !in listOf(200, 206)) throw UpdateFailure("更新包暂时无法下载，请重试。")
            read(http)
        }
    }

    private fun httpPort(uri: URI) = if (uri.port == -1) 80 else uri.port

    private suspend fun <T> request(uri: URI, allowHttp: Boolean, offset: Long = 0, read: suspend (HttpURLConnection) -> T): T {
        val allowedScheme = uri.scheme == "https" || (allowHttp && uri.scheme == "http")
        if (!allowedScheme || uri.host == null || uri.userInfo != null || uri.fragment != null || uri.port !in -1..65535 || uri.port == 0) {
            throw UpdateFailure("更新链接无效，其他下载地址必须使用 HTTPS。")
        }
        val http = (uri.toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        return try { read(http) } finally { http.disconnect() }
    }
}
