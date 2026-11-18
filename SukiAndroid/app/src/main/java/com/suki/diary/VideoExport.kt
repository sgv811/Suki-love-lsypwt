package com.suki.diary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.VideoCompositorSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val CollageWidth = 720
private const val CollageHeight = 1280
private const val PanelHeight = CollageWidth * 9 / 16

@OptIn(UnstableApi::class)
internal suspend fun exportSukiLog(
    context: Context,
    first: File,
    second: File,
    mine: Entry,
    partner: Entry,
    show24Hours: Boolean,
): File {
    val output = File(context.cacheDir, "sukilog-" + UUID.randomUUID() + ".mp4")
    val placeholder = File(context.cacheDir, "suki-" + UUID.randomUUID() + ".png")
    var completed = false
    try {
        val composition = withContext(Dispatchers.IO) {
            if (!first.isFile || !second.isFile) throw IOException("双方的视频还未下载完成")
            makePlaceholder(context, placeholder, mine.displayTime(show24Hours))
            val suki = MediaItem.Builder().setUri(Uri.fromFile(placeholder)).setMimeType(MimeTypes.IMAGE_PNG)
                .setImageDurationMs(SukiLogDurationMillis).build()
            // The first video sequence supplies the 3-second, 30 fps timeline for both clips.
            Composition.Builder(
                EditedMediaItemSequence.Builder(EditedMediaItem.Builder(suki).setFrameRate(30).build()).build(),
                EditedMediaItemSequence.Builder(editedClip(context, first, Person.Me, mine, show24Hours)).build(),
                EditedMediaItemSequence.Builder(editedClip(context, second, Person.Partner, partner, show24Hours)).build(),
            )
                .setVideoCompositorSettings(CollageLayout())
                .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                .build()
        }
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (continuation.isActive) continuation.resumeWithException(exportException)
                        }
                    }).build()
                continuation.invokeOnCancellation { Handler(Looper.getMainLooper()).post { transformer.cancel() } }
                try {
                    transformer.start(composition, output.absolutePath)
                } catch (error: RuntimeException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        }
        setSukiLogDuration(output)
        completed = true
        return output
    } finally {
        placeholder.delete()
        if (!completed) output.delete()
    }
}

@OptIn(UnstableApi::class)
private class CollageLayout : VideoCompositorSettings {
    private val panelOffset = 2f * PanelHeight / CollageHeight
    private val positions = listOf(0f, panelOffset, -panelOffset).map {
        OverlaySettings.Builder().setBackgroundFrameAnchor(0f, it).build()
    }

    override fun getOutputSize(inputSizes: List<Size>): Size = Size(CollageWidth, CollageHeight)

    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings = positions[inputId]
}

@OptIn(UnstableApi::class)
private fun editedClip(
    context: Context, file: File, person: Person, entry: Entry, show24Hours: Boolean,
): EditedMediaItem {
    val effects = mutableListOf<Effect>()
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val turn = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val portrait = if (turn % 180 == 0) height > width else width > height
        if (portrait) effects += ScaleAndRotateTransformation.Builder().setRotationDegrees(-PortraitTurnDegrees).build()
    } finally {
        retriever.release()
    }
    effects += Presentation.createForWidthAndHeight(CollageWidth, PanelHeight, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
    val caption = Bitmap.createBitmap(CollageWidth, PanelHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(caption)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = if (person == Person.Me) Color.rgb(255, 204, 127) else Color.rgb(255, 193, 210)
    canvas.drawCircle(39f, 39f, 23f, paint)
    paint.color = Color.rgb(57, 53, 51)
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = if (person == Person.Me) 23f else 16f
    canvas.drawText(person.title, 39f, 39f - (paint.ascent() + paint.descent()) / 2, paint)
    drawLabel(canvas, person.title, 72f, 49f, 27f)
    ContextCompat.getDrawable(context, entry.mood.stickerId())?.apply {
        setBounds(CollageWidth - 62, 16, CollageWidth - 16, 62)
        draw(canvas)
    }
    drawLabel(canvas, entry.displayTime(show24Hours), CollageWidth / 2f, 201f, 68f, Paint.Align.CENTER)
    val note = entry.note.lineSequence().firstOrNull().orEmpty()
    if (note.isNotBlank()) {
        val notePaint = TextPaint().apply { textSize = 29f }
        val label = TextUtils.ellipsize(note, notePaint, CollageWidth - 56f, TextUtils.TruncateAt.END)
        drawLabel(canvas, label.toString(), CollageWidth / 2f, 257f, 29f, Paint.Align.CENTER)
    }
    effects += OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(caption)))
    val media = MediaItem.Builder().setUri(Uri.fromFile(file))
        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(SukiLogDurationMillis).build())
        .build()
    return EditedMediaItem.Builder(media).setEffects(Effects(emptyList(), effects)).build()
}

private fun makePlaceholder(context: Context, file: File, time: String) {
    val image = Bitmap.createBitmap(CollageWidth, PanelHeight, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(image)
        canvas.drawColor(Color.BLACK)
        ContextCompat.getDrawable(context, R.drawable.ic_suki)?.apply {
            setBounds(15, 15, 63, 63)
            draw(canvas)
        }
        drawLabel(canvas, "小suki", 72f, 49f, 27f)
        drawLabel(canvas, time, CollageWidth / 2f, 201f, 68f, Paint.Align.CENTER)
        drawLabel(canvas, "Zzz", CollageWidth / 2f, 273f, 33f, Paint.Align.CENTER, Color.rgb(146, 197, 232))
        if (!file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }) {
            throw IOException("小 Suki 占位画面生成失败")
        }
    } finally {
        image.recycle()
    }
}

private fun drawLabel(
    canvas: Canvas,
    text: String,
    x: Float,
    baseline: Float,
    size: Float,
    align: Paint.Align = Paint.Align.LEFT,
    color: Int = Color.WHITE,
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textAlign = align
        textSize = size
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setShadowLayer(4f, 0f, 1f, Color.BLACK)
    }
    canvas.drawText(text, x, baseline, paint)
}
