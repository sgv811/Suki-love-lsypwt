package com.suki.diary

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class Person(val title: String) { Me("我"), Partner("对方") }

enum class Mood(val title: String) {
    Love("心动"), Happy("开心"), Sad("伤心"), Calm("平静"),
    Irritated("烦躁"), Tired("心累"), Angry("生气"), Excited("兴奋"),
}

data class Entry(
    val mood: Mood, val note: String, val time: String, val clip: String, val recordedAt: Instant? = null,
)
data class Day(val me: Entry? = null, val partner: Entry? = null) {
    fun entry(person: Person) = if (person == Person.Me) me else partner
    fun put(person: Person, entry: Entry) = if (person == Person.Me) copy(me = entry) else copy(partner = entry)
}

data class SukiSettings(
    val pushReminder: Boolean = false,
    val reminderHour: Int = 21,
    val reminderMinute: Int = 0,
    val remindAtCheckIn: Boolean = false,
)

class DiaryState(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("sukilog", 0)
    private val backgroundFile = AtomicFile(File(application.filesDir, "home-background"))
    private val unifiedBackgroundFile = AtomicFile(File(application.filesDir, "unified-background"))
    private data class SpaceBackground(val scope: String, val bitmap: Bitmap?)
    private val spaceBackgroundLock = Mutex()
    private var cachedSpaceBackground by mutableStateOf<SpaceBackground?>(null)
    var homeBackground by mutableStateOf<Bitmap?>(null)
        private set
    var homeBackgroundReady by mutableStateOf(false)
        private set
    var homeBackgroundUpdating by mutableStateOf(false)
        private set
    var homeBackgroundError by mutableStateOf<String?>(null)
        private set
    private val backgroundLoad = viewModelScope.launch {
        try {
            homeBackground = withContext(Dispatchers.IO) {
                readBackground(backgroundFile)
            }
        } finally {
            homeBackgroundReady = true
        }
    }

    internal var unifiedBackground by mutableStateOf<Bitmap?>(null)
        private set
    internal var unifiedBackgroundUpdating by mutableStateOf(true)
        private set
    internal var unifiedBackgroundError by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            try {
                unifiedBackground = withContext(Dispatchers.IO) { readBackground(unifiedBackgroundFile) }
            } finally {
                unifiedBackgroundUpdating = false
            }
        }
    }

    var mediaConnection by mutableStateOf(
        MediaConnection(preferences.getString("mediaUrl", null) ?: normalizeMediaUrl(HostedMediaServer).orEmpty()),
    )
        private set
    var recentBackendAddresses by mutableStateOf(backendHistory())
        private set
    var settings by mutableStateOf(
        SukiSettings(
            pushReminder = preferences.getBoolean("pushReminder", false),
            reminderHour = preferences.getInt("reminderHour", 21),
            remindAtCheckIn = preferences.getBoolean("remindAtCheckIn", false),
            reminderMinute = preferences.getInt("reminderMinute", 0),
        ),
    )
        private set

    fun updateMediaConnection(value: MediaConnection) {
        mediaConnection = value
        recentBackendAddresses = recentAddresses(listOf(value.baseUrl) + recentBackendAddresses)
        preferences.edit().putString("mediaUrl", value.baseUrl).remove("mediaToken")
            .putString("recentBackendAddresses", JSONArray(recentBackendAddresses).toString()).apply()
    }

    private fun backendHistory(): List<String> {
        val stored = runCatching { JSONArray(preferences.getString("recentBackendAddresses", "[]")) }.getOrNull()
        val values = stored?.let { entries -> (0 until entries.length()).map { entries.optString(it) } }.orEmpty()
        return recentAddresses(listOf(mediaConnection.baseUrl) + values)
    }

    private fun recentAddresses(values: List<String>): List<String> = values.mapNotNull(::normalizeMediaUrl)
        .filterNot { it == normalizeMediaUrl(HostedMediaServer) }.distinct().take(4)

    fun updateSettings(value: SukiSettings) {
        val reminderChanged = settings.pushReminder != value.pushReminder ||
            settings.reminderHour != value.reminderHour || settings.reminderMinute != value.reminderMinute ||
            settings.remindAtCheckIn != value.remindAtCheckIn
        settings = value
        preferences.edit()
            .putBoolean("pushReminder", value.pushReminder)
            .putInt("reminderHour", value.reminderHour)
            .putInt("reminderMinute", value.reminderMinute)
            .putBoolean("remindAtCheckIn", value.remindAtCheckIn)
            .apply()
        if (reminderChanged) SukiReminderScheduler.scheduleNext(getApplication())
    }

    fun updateHomeBackground(crop: Bitmap?) {
        if (homeBackgroundUpdating) return
        homeBackgroundUpdating = true
        homeBackgroundError = null
        viewModelScope.launch {
            try {
                backgroundLoad.join()
                homeBackground = withContext(Dispatchers.IO) { saveBackground(backgroundFile, crop) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                homeBackgroundError = if (crop == null) "无法恢复首页默认背景。" else "无法更换首页背景，请重新选择图片。"
            } finally {
                homeBackgroundUpdating = false
            }
        }
    }

    internal fun updateUnifiedBackground(crop: Bitmap?) {
        if (unifiedBackgroundUpdating) {
            crop?.recycle()
            return
        }
        unifiedBackgroundUpdating = true
        unifiedBackgroundError = null
        viewModelScope.launch {
            try {
                unifiedBackground = withContext(Dispatchers.IO) { saveBackground(unifiedBackgroundFile, crop) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                unifiedBackgroundError = if (crop == null) "无法恢复默认统一背景。" else "无法保存统一背景，请重新选择图片。"
            } finally {
                unifiedBackgroundUpdating = false
            }
        }
    }

    internal fun isSpaceBackgroundReady(scope: String): Boolean = cachedSpaceBackground?.scope == scope

    internal fun spaceBackground(scope: String): Bitmap? =
        cachedSpaceBackground?.takeIf { it.scope == scope }?.bitmap

    internal suspend fun loadSpaceBackground(scope: String) = spaceBackgroundLock.withLock {
        if (isSpaceBackgroundReady(scope)) return@withLock
        val bitmap = withContext(Dispatchers.IO) { readBackground(spaceBackgroundFile(scope)) }
        cachedSpaceBackground = SpaceBackground(scope, bitmap)
    }

    private fun spaceBackgroundFile(scope: String) =
        AtomicFile(File(getApplication<Application>().filesDir, "space-background-$scope"))

    private fun readBackground(file: AtomicFile): Bitmap? =
        runCatching { file.openRead().use { if (it.channel.size() == 0L) null else BitmapFactory.decodeStream(it) } }.getOrNull()

    private fun saveBackground(file: AtomicFile, bitmap: Bitmap?): Bitmap? {
        try {
            val stream = file.startWrite()
            try {
                // An empty file records the default while replacing the previous custom image atomically.
                if (bitmap != null) {
                    val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (!bitmap.compress(format, 88, stream)) throw IOException("背景图片无法保存")
                }
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
            return bitmap
        } catch (error: Exception) {
            bitmap?.recycle()
            throw error
        }
    }
}

private val clock24 = DateTimeFormatter.ofPattern("HH:mm")
fun Entry.displayTime(show24Hours: Boolean): String = if (show24Hours) time else {
    LocalTime.parse(time, clock24).format(DateTimeFormatter.ofPattern("a h:mm", java.util.Locale.SIMPLIFIED_CHINESE))
}

const val PortraitTurnDegrees = 90f

fun orientedVideoFrame(file: File): Bitmap? = runCatching {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        val original = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@runCatching null
        val degrees = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            ?.toIntOrNull()?.let { ((it % 360) + 360) % 360 } ?: 0
        if (degrees == 0) return@runCatching original
        // MediaMetadataRetriever reports the correction angle opposite to the bitmap transform needed here.
        val rotation = Matrix().apply { setRotate(-degrees.toFloat()) }
        Bitmap.createBitmap(original, 0, 0, original.width, original.height, rotation, true).also {
            if (it !== original) original.recycle()
        }
    } finally {
        retriever.release()
    }
}.getOrNull()

fun landscapeFrame(file: File): Bitmap? {
    val oriented = orientedVideoFrame(file) ?: return null
    return oriented.asLandscapeFrame().also { if (it !== oriented) oriented.recycle() }
}

internal fun Bitmap.asLandscapeFrame(degrees: Float = PortraitTurnDegrees): Bitmap {
    if (width >= height) return this
    val rotation = Matrix().apply { setRotate(degrees) }
    return Bitmap.createBitmap(this, 0, 0, width, height, rotation, true)
}
