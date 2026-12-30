package com.suki.diary

import android.graphics.BitmapFactory
import androidx.compose.ui.platform.LocalInspectionMode

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun BackgroundOptionsDialog(
    title: String, hasCustomBackground: Boolean, dismiss: () -> Unit,
    choose: () -> Unit, restoreDefault: () -> Unit,
) {
    SukiDialog(title, dismiss, button = "选择图片", confirm = choose,
        cancelLabel = if (hasCustomBackground) "恢复默认" else null, cancel = restoreDefault)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun BackgroundCropDialog(
    uri: Uri, targetSize: IntSize, dismiss: () -> Unit, title: String = "裁剪背景", save: (Bitmap) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ratio = targetSize.width.toFloat() / targetSize.height
    val inspection = LocalInspectionMode.current
    var photo by remember(uri, inspection) {
        mutableStateOf(if (inspection) BitmapFactory.decodeResource(context.resources, R.drawable.sk_pet_photo) else null)
    }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var preparing by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        if (inspection) return@LaunchedEffect
        try {
            photo = withContext(Dispatchers.IO) { decodeSelectedPhoto(context, uri, 2048, 3_000_000L) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "无法打开这张图片，请重新选择"
        }
    }

    val close: () -> Unit = { if (!preparing) dismiss() }
    SukiDialog(title, dismiss = close) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val bitmap = photo
            if (bitmap != null) {
                var frame by remember { mutableStateOf(IntSize.Zero) }
                var zoom by remember(frame, bitmap) { mutableFloatStateOf(1f) }
                var offset by remember(frame, bitmap) { mutableStateOf(Offset.Zero) }
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                fun transform(nextZoom: Float, pan: Offset, pivot: Offset) {
                    if (frame.width == 0 || frame.height == 0) return
                    val now = nextZoom.coerceIn(1f, 6f)
                    val nextOffset = (offset - pivot) * (now / zoom) + pivot + pan
                    val scale = coverScale(bitmap, frame) * now
                    val maxX = ((bitmap.width * scale - frame.width) / 2f).coerceAtLeast(0f)
                    val maxY = ((bitmap.height * scale - frame.height) / 2f).coerceAtLeast(0f)
                    zoom = now
                    offset = Offset(nextOffset.x.coerceIn(-maxX, maxX), nextOffset.y.coerceIn(-maxY, maxY))
                }
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val frameWidth = minOf(maxWidth, 300.dp * ratio)
                    Canvas(
                        Modifier.width(frameWidth).aspectRatio(ratio).clipToBounds().border(1.dp, PromptOutline)
                            .onSizeChanged { frame = it }
                            .pointerInput(bitmap, frame, preparing) {
                                if (preparing) return@pointerInput
                                detectTransformGestures { centroid, pan, pinch, _ ->
                                    val pivot = centroid - Offset(frame.width / 2f, frame.height / 2f)
                                    transform(zoom * pinch, pan, pivot)
                                }
                            },
                    ) {
                        if (frame.width == 0 || frame.height == 0) return@Canvas
                        val scale = coverScale(bitmap, frame) * zoom
                        val width = bitmap.width * scale
                        val height = bitmap.height * scale
                        drawImage(
                            image,
                            dstOffset = IntOffset(((size.width - width) / 2f + offset.x).roundToInt(),
                                ((size.height - height) / 2f + offset.y).roundToInt()),
                            dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
                        )
                    }
                }
                Text("拖动调整位置，双指或拖动 Suki 图标缩放", color = Muted, fontSize = 12.sp)
                Slider(
                    value = zoom,
                    onValueChange = { transform(it, Offset.Zero, Offset.Zero) },
                    valueRange = 1f..6f,
                    enabled = !preparing,
                    colors = SliderDefaults.colors(activeTrackColor = PromptAction, inactiveTrackColor = LogPeach),
                    thumb = { SukiAppIcon(Modifier.size(32.dp)) },
                )
                error?.let { Text(it, color = Ink, fontSize = 13.sp) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Primary("取消", dismiss, Modifier.weight(1f), enabled = !preparing, quiet = true)
                    Primary(if (preparing) "处理中…" else "使用此裁剪", {
                        preparing = true
                        val cropFrame = frame
                        val scale = coverScale(bitmap, cropFrame) * zoom
                        val shift = offset
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.Default) {
                                    renderBackgroundCrop(bitmap, cropFrame, targetSize, scale, shift)
                                }
                                save(result)
                                dismiss()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "无法裁剪这张图片，请重试"
                            } finally {
                                preparing = false
                            }
                        }
                    }, Modifier.weight(1f), enabled = !preparing && frame.width > 0 && frame.height > 0)
                }
            } else {
                Text(error ?: "正在打开图片…", color = Muted, fontSize = 13.sp)
                Primary("取消", dismiss, Modifier.fillMaxWidth(), quiet = true)
            }
        }
    }
}

private fun coverScale(bitmap: Bitmap, frame: IntSize) =
    maxOf(frame.width.toFloat() / bitmap.width, frame.height.toFloat() / bitmap.height)

private fun renderBackgroundCrop(bitmap: Bitmap, frame: IntSize, target: IntSize, scale: Float, offset: Offset): Bitmap {
    val outputScale = minOf(1f, 2048f / maxOf(target.width, target.height))
    val width = (target.width * outputScale).roundToInt().coerceAtLeast(1)
    val height = (target.height * outputScale).roundToInt().coerceAtLeast(1)
    val frameScale = maxOf(width.toFloat() / frame.width, height.toFloat() / frame.height)
    val imageWidth = bitmap.width * scale * frameScale
    val imageHeight = bitmap.height * scale * frameScale
    val left = (width - imageWidth) / 2f + offset.x * frameScale
    val top = (height - imageHeight) / 2f + offset.y * frameScale
    val crop = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    crop.setHasAlpha(bitmap.hasAlpha())
    val bounds = RectF(left, top, left + imageWidth, top + imageHeight)
    android.graphics.Canvas(crop).drawBitmap(bitmap, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
    return crop
}
