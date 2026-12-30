package com.suki.diary

import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.MirrorMode
import androidx.camera.core.TorchState
import androidx.camera.core.Preview as CameraPreview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private const val CaptureDurationSeconds = 3
private const val NanosPerSecond = 1_000_000_000L

@Composable
fun CaptureScreen(makeFile: () -> File, back: () -> Unit, ready: (File) -> Unit) {
    CaptureContent(makeFile, back, ready, useCamera = true)
}

@Composable
private fun CaptureContent(makeFile: () -> File, back: () -> Unit, ready: (File) -> Unit, useCamera: Boolean) {
    val context = LocalContext.current
    val owner = if (useCamera) LocalLifecycleOwner.current else null
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }
    val previewView = remember(context, useCamera) {
        if (useCamera) PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        } else null
    }
    val delivered by rememberUpdatedState(ready)
    var granted by remember {
        mutableStateOf(useCamera && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissions = if (useCamera) rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = it[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    } else null
    var front by rememberSaveable { mutableStateOf(true) }
    var countdown by rememberSaveable { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableIntStateOf(1) }
    var torch by remember { mutableStateOf(false) }
    var hasBoth by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var finalizing by remember { mutableStateOf(false) }
    var durationNanos by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var active by remember { mutableStateOf(true) }
    val time = remember { LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) }

    DisposableEffect(Unit) {
        active = true
        onDispose { active = false; recording?.close() }
    }
    DisposableEffect(granted, front, owner, previewView) {
        var currentProvider: ProcessCameraProvider? = null
        var preview: CameraPreview? = null
        var capture: VideoCapture<Recorder>? = null
        var disposed = false
        if (granted && owner != null && previewView != null) {
            error = null
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!disposed) {
                    try {
                        val provider = future.get()
                        currentProvider = provider
                        val hasFront = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                        val hasBack = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                        hasBoth = hasFront && hasBack
                        val selector = when {
                            front && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                            hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                            hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                            else -> throw IllegalStateException("No camera")
                        }
                        val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                        val previewUse = CameraPreview.Builder().setTargetRotation(rotation).build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val recorder = Recorder.Builder().setQualitySelector(
                            QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)),
                        ).build()
                        val captureUse = VideoCapture.Builder(recorder).setTargetRotation(rotation)
                            .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
                        camera = provider.bindToLifecycle(owner, selector, previewUse, captureUse)
                        preview = previewUse
                        capture = captureUse
                        video = captureUse
                        zoom = 1
                        torch = false
                    } catch (_: Exception) {
                        error = "无法打开相机，请返回后重试"
                    }
                }
            }, executor)
        }
        onDispose {
            disposed = true
            preview?.let { currentProvider?.unbind(it) }
            capture?.let { currentProvider?.unbind(it) }
            video = null
            camera = null
        }
    }
    val torchState = camera?.cameraInfo?.torchState
    DisposableEffect(torchState, owner) {
        val observer = Observer<Int> { torch = it == TorchState.ON }
        if (owner != null) torchState?.observe(owner, observer)
        onDispose { torchState?.removeObserver(observer) }
    }
    fun start() {
        val source = video?.output ?: return
        durationNanos = 0L
        val file = try {
            makeFile()
        } catch (failure: java.io.IOException) {
            error = failure.message ?: "无法创建录像，请返回后重试"
            return
        }
        runCatching {
            val options = FileOutputOptions.Builder(file)
                .setDurationLimitMillis(CaptureDurationSeconds * 1_000L)
                .build()
            var staged = source.prepareRecording(context, options)
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                staged = staged.withAudioEnabled()
            }
            staged.start(executor) { event ->
                if (event is VideoRecordEvent.Status) durationNanos = event.recordingStats.recordedDurationNanos
                if (event is VideoRecordEvent.Finalize) {
                    durationNanos = event.recordingStats.recordedDurationNanos
                    recording = null
                    finalizing = false
                    val saved = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    if (active && saved && file.length() >= 16L) {
                        delivered(file)
                    } else {
                        file.delete()
                        if (active) error = "录像未保存，请重新拍摄"
                    }
                }
            }
        }.onSuccess {
            error = null
            recording = it
        }.onFailure {
            file.delete()
            error = "无法开始录像，请重试"
        }
    }
    LaunchedEffect(count) {
        if (count > 0) {
            delay(1000)
            val last = count == 1
            count--
            if (last) start()
        }
    }
    val busy = recording != null || count != 0 || finalizing
    Column(
        Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            Modifier.weight(1f).fillMaxWidth().logPanel(24.dp, 7.dp).background(Color(0xFF292631)),
        ) {
            if (granted && previewView != null) {
                AndroidView(factory = { previewView }, Modifier.matchParentSize())
            }
            Spacer(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .38f), .2f to Color.Transparent,
                .76f to Color.Transparent, 1f to Color.Black.copy(alpha = .36f),
            )))
            if (useCamera && !granted) {
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = 15.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("允许访问相机后即可拍摄", color = ColorWhite, textAlign = TextAlign.Center)
                    CompositionLocalProvider(LocalPeachControls provides true) {
                        Primary("授权相机", { permissions?.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) })
                    }
                }
            }
            CameraViewportAction(CaptureSymbol.Close, "关闭相机",
                Modifier.align(Alignment.TopStart).padding(8.dp), click = back)
            if (!useCamera || camera?.cameraInfo?.hasFlashUnit() == true) {
                CameraViewportAction(
                    if (torch) CaptureSymbol.FlashOn else CaptureSymbol.FlashOff,
                    if (torch) "关闭闪光灯" else "开启闪光灯",
                    Modifier.align(Alignment.TopEnd).padding(8.dp),
                    tint = if (torch) LogGradientStart else ColorWhite,
                    state = if (torch) "开启" else "关闭",
                ) {
                    if (useCamera) camera?.cameraControl?.enableTorch(!torch) else torch = !torch
                }
            }
            if (!useCamera || camera != null) {
                CaptureTime(
                    time, count, recording != null || finalizing, durationNanos / NanosPerSecond,
                    if (count > 0) Modifier.align(Alignment.Center)
                    else Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                )
                if (!busy) {
                    LandscapeCaptureHint(Modifier.align(Alignment.Center))
                }
                val maxZoom = if (useCamera) camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1f else 2f
                CameraZoom(zoom, maxZoom, count == 0 && !finalizing, Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                    camera?.cameraControl?.setZoomRatio(it.toFloat())
                    zoom = it
                }
            }
        }
        error?.let {
            Text(it, color = Color(0xFF9B3B2E), fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.CenterHorizontally).background(LogPeach, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp))
        }
        Row(
            Modifier.fillMaxWidth().logPanel(24.dp, 8.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            CameraOption(CaptureSymbol.Delay, "延迟", enabled = !busy, state = if (countdown) "3 秒" else "关闭") { countdown = !countdown }
            CaptureShutter(
                recording = recording != null,
                enabled = (!useCamera || video != null) && !finalizing,
                label = when {
                    finalizing -> "正在保存录像"
                    recording != null -> "结束录像"
                    count > 0 -> "取消倒计时"
                    else -> "开始录像"
                },
            ) {
                val current = recording
                when {
                    current != null -> {
                        finalizing = true
                        current.stop()
                    }
                    count > 0 -> count = 0
                    countdown -> count = 3
                    else -> start()
                }
            }
            CameraOption(CaptureSymbol.Flip, "翻转", enabled = (!useCamera || hasBoth) && !busy) { front = !front }
        }
    }
}

@Composable
private fun CaptureShutter(recording: Boolean, enabled: Boolean, label: String, click: () -> Unit) {
    val diameter by animateDpAsState(if (recording) 34.dp else 57.dp, label = "shutter size")
    val corner by animateDpAsState(if (recording) 9.dp else 30.dp, label = "shutter corners")
    val top by animateColorAsState(if (recording) Color(0xFFF88170) else LogGradientStart, label = "shutter highlight")
    val bottom by animateColorAsState(if (recording) Color(0xFFD8483D) else LogGradientEnd, label = "shutter fill")
    val alpha = if (enabled) 1f else .45f
    Box(
        Modifier.size(73.dp).clip(CircleShape).background(ColorWhite)
            .border(2.dp, bottom.copy(alpha = alpha), CircleShape).press(click, enabled, showIndication = false)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(diameter).clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(top.copy(alpha = alpha), bottom.copy(alpha = alpha)))))
    }
}

@Composable
private fun CameraZoom(selected: Int, maxZoom: Float, enabled: Boolean, modifier: Modifier, select: (Int) -> Unit) {
    Box(modifier.clip(CircleShape).background(Color(0x88000000)).padding(horizontal = 4.dp)) {
        SlidingSelectionIndicator(selected - 1, 2, LogPeach)
        Row(Modifier.selectableGroup()) {
            for (ratio in 1..2) {
                Box(
                    Modifier.size(48.dp, 44.dp).selectable(
                        selected = selected == ratio, enabled = enabled && ratio <= maxZoom,
                        role = Role.RadioButton, interactionSource = null, indication = null, onClick = { select(ratio) },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    val color by animateColorAsState(
                        if (selected == ratio) LogInk else ColorWhite.copy(alpha = if (ratio <= maxZoom) 1f else .45f),
                        label = "zoom label",
                    )
                    Text("$ratio×", color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun CaptureTime(time: String, countdown: Int, recording: Boolean, seconds: Long, modifier: Modifier) {
    val elapsed = seconds.coerceAtMost(CaptureDurationSeconds.toLong())
    val display = when {
        countdown > 0 -> countdown.toString()
        recording -> "${elapsed}s / ${CaptureDurationSeconds}s"
        else -> "$time · ${CaptureDurationSeconds}s"
    }
    val description = when {
        countdown > 0 -> "倒计时 $countdown 秒"
        recording -> "已录像 $elapsed 秒，共 $CaptureDurationSeconds 秒"
        else -> "当前时间 $time，录像时长 $CaptureDurationSeconds 秒"
    }
    Row(
        modifier.widthIn(min = if (countdown > 0) 82.dp else 74.dp).heightIn(min = if (countdown > 0) 82.dp else 34.dp)
            .clip(CircleShape).background(Color(0x99000000))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (recording) Spacer(Modifier.size(7.dp).background(Color(0xFFFF695D), CircleShape))
        Text(display, color = ColorWhite, fontSize = if (countdown > 0) 40.sp else 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { contentDescription = description })
    }
}

private enum class CaptureSymbol { Close, FlashOn, FlashOff, Flip, Delay }

@Composable
private fun CaptureIcon(symbol: CaptureSymbol, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (symbol) {
                CaptureSymbol.Close -> {
                    drawLine(color, Offset(6f, 6f), Offset(18f, 18f), stroke.width, StrokeCap.Round)
                    drawLine(color, Offset(18f, 6f), Offset(6f, 18f), stroke.width, StrokeCap.Round)
                }
                CaptureSymbol.FlashOn, CaptureSymbol.FlashOff -> {
                    val bolt = Path().apply {
                        moveTo(13.5f, 2.5f); lineTo(5.5f, 13.1f); lineTo(11.1f, 13.1f)
                        lineTo(10.5f, 21.5f); lineTo(18.5f, 10.9f); lineTo(12.9f, 10.9f); close()
                    }
                    if (symbol == CaptureSymbol.FlashOn) drawPath(bolt, color) else {
                        val clearance = Path().apply {
                            moveTo(1.5f, 4.6f); lineTo(4.6f, 1.5f); lineTo(22.5f, 19.4f); lineTo(19.4f, 22.5f); close()
                        }
                        clipPath(clearance, ClipOp.Difference) { drawPath(bolt, color, style = stroke) }
                        drawLine(color, Offset(3f, 3f), Offset(21f, 21f), stroke.width, StrokeCap.Round)
                    }
                }
                CaptureSymbol.Flip -> drawPath(Path().apply {
                    moveTo(3.5f, 10f); cubicTo(5f, 5.5f, 10f, 4f, 18.8f, 6f)
                    moveTo(16.2f, 2.7f); lineTo(19.5f, 6.3f); lineTo(16.1f, 9.2f)
                    moveTo(20.5f, 14f); cubicTo(19f, 18.5f, 14f, 20f, 5.2f, 18f)
                    moveTo(7.8f, 21.3f); lineTo(4.5f, 17.7f); lineTo(7.9f, 14.8f)
                }, color, style = stroke)
                CaptureSymbol.Delay -> {
                    drawCircle(color, radius = 7.4f, center = Offset(12f, 13.4f), style = stroke)
                    drawPath(Path().apply {
                        moveTo(9.5f, 2.6f); lineTo(14.5f, 2.6f)
                        moveTo(12f, 2.6f); lineTo(12f, 5.8f)
                        moveTo(12f, 9.2f); lineTo(12f, 13.4f); lineTo(14.8f, 15.1f)
                    }, color, style = stroke)
                }
            }
        }
    }
}

@Composable
private fun CameraOption(symbol: CaptureSymbol, label: String, enabled: Boolean, state: String? = null, click: () -> Unit) {
    Column(
        Modifier.size(72.dp, 68.dp)
            .clickable(interactionSource = null, indication = null, enabled = enabled, role = Role.Button, onClick = click)
            .semantics { if (state != null) stateDescription = state },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        val selected = state == "3 秒"
        val color = when {
            !enabled -> LogMuted.copy(alpha = .55f)
            selected -> LogOrange
            else -> LogControlInk
        }
        Box(Modifier.size(38.dp).background(if (selected) LogPeach else ColorWhite.copy(alpha = .75f), CircleShape),
            contentAlignment = Alignment.Center) {
            CaptureIcon(symbol, color)
        }
        Text(if (selected) "$label 3 秒" else label, color = color, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Preview(name = "拍摄", widthDp = 360, heightDp = 780)
@Composable
private fun CaptureScreenPreview() = SukiTheme {
    Box(Modifier.fillMaxSize().logBackground()) {
        CaptureContent(makeFile = { error("预览不会创建录像文件") }, back = {}, ready = {}, useCamera = false)
    }
}

@Composable
private fun CameraViewportAction(
    symbol: CaptureSymbol, label: String, modifier: Modifier, tint: Color = ColorWhite,
    state: String? = null, click: () -> Unit,
) {
    Box(modifier.size(44.dp).clip(CircleShape).press(click, showIndication = false)
        .background(Color.Black.copy(alpha = .48f), CircleShape).semantics {
            contentDescription = label
            if (state != null) stateDescription = state
        }, contentAlignment = Alignment.Center) {
        CaptureIcon(symbol, tint)
    }
}

@Composable
private fun LandscapeCaptureHint(modifier: Modifier = Modifier) {
    Canvas(modifier.size(90.dp, 88.dp)) {
        val w = size.width
        val h = size.height
        val ink = Color.White.copy(alpha = .82f)
        // 身体：躺倒的肩部轮廓——右半椭圆，平边贴画布左缘（模拟裁切），弧面朝向右侧的头
        val rx = w * 0.38f
        val ry = h * 0.41f
        val body = Path().apply {
            arcTo(
                Rect(Offset(-rx, h / 2 - ry), Size(rx * 2, ry * 2)),
                startAngleDegrees = -90f,
                sweepAngleDegrees = 180f,
                forceMoveTo = true,
            )
            close()
        }
        drawPath(body, ink)
        // 头：圆形，位于右侧
        drawCircle(ink, radius = h * 0.24f, center = Offset(w * 0.68f, h / 2f))
    }
}
