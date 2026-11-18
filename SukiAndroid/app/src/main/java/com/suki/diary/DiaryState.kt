package com.suki.diary

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class Person(val title: String) { Me("我"), Partner("对方") }

enum class Mood(val title: String) {
    Love("心动"), Happy("开心"), Sad("伤心"), Calm("平静"),
    Irritated("烦躁"), Tired("心累"), Angry("生气"), Excited("兴奋"),
}

data class Entry(val mood: Mood, val note: String, val time: String, val clip: String)
data class Day(val me: Entry? = null, val partner: Entry? = null) {
    fun entry(person: Person) = if (person == Person.Me) me else partner
    fun put(person: Person, entry: Entry) = if (person == Person.Me) copy(me = entry) else copy(partner = entry)
}

data class SukiSettings(
    val partnerFirst: Boolean = false,
    val pushReminder: Boolean = false,
    val homeShortcut: Boolean = false,
    val show24Hours: Boolean = true,
    val reminderHour: Int = 21,
    val reminderMinute: Int = 0,
)

class DiaryState(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("sukilog", 0)
    var mediaConnection by mutableStateOf(
        MediaConnection(preferences.getString("mediaUrl", "").orEmpty()),
    )
        private set
    var settings by mutableStateOf(
        SukiSettings(
            preferences.getBoolean("partnerFirst", false),
            preferences.getBoolean("pushReminder", false),
            preferences.getBoolean("homeShortcut", false),
            preferences.getBoolean("show24Hours", true),
            preferences.getInt("reminderHour", 21),
            preferences.getInt("reminderMinute", 0),
        ),
    )
        private set

    fun updateMediaConnection(value: MediaConnection) {
        mediaConnection = value
        preferences.edit().putString("mediaUrl", value.baseUrl).remove("mediaToken").apply()
    }

    fun updateSettings(value: SukiSettings) {
        settings = value
        preferences.edit()
            .putBoolean("partnerFirst", value.partnerFirst)
            .putBoolean("pushReminder", value.pushReminder)
            .putBoolean("homeShortcut", value.homeShortcut)
            .putBoolean("show24Hours", value.show24Hours)
            .putInt("reminderHour", value.reminderHour)
            .putInt("reminderMinute", value.reminderMinute)
            .apply()
        SukiReminderScheduler.update(getApplication(), value)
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
    if (oriented.width >= oriented.height) return oriented
    val rotation = Matrix().apply { setRotate(PortraitTurnDegrees) }
    return Bitmap.createBitmap(oriented, 0, 0, oriented.width, oriented.height, rotation, true).also {
        if (it !== oriented) oriented.recycle()
    }
}
