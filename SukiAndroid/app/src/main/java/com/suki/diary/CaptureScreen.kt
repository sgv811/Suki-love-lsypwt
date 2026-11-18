package com.suki.diary

import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.MirrorMode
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    val scope = rememberCoroutineScope()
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
    var zoom by remember { mutableFloatStateOf(1f) }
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
                        zoom = 1f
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
    fun start() {
        val source = video?.output ?: return
        durationNanos = 0L
        val file = makeFile()
        val options = FileOutputOptions.Builder(file).setDurationLimitMillis(SukiLogDurationMillis).build()
        var staged = source.prepareRecording(context, options)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            staged = staged.withAudioEnabled()
        }
        runCatching {
            staged.start(executor) { event ->
                if (event is VideoRecordEvent.Status) durationNanos = event.recordingStats.recordedDurationNanos
                if (event is VideoRecordEvent.Finalize) {
                    recording = null
                    val reachedLimit = event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    if (active && reachedLimit && file.length() > 0) {
                        finalizing = true
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            var deliveredFile = false
                            try {
                                setSukiLogDuration(file)
                                if (active) {
                                    delivered(file)
                                    deliveredFile = true
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                if (active) error = "录像未保存，请重新拍摄"
                            } finally {
                                if (!deliveredFile) file.delete()
                                finalizing = false
                            }
                        }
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
    val shutter by animateColorAsState(if (recording == null) Gold else Color(0xFFDD6456), label = "recording shutter")
    Column(
        Modifier.fillMaxSize().background(Paper).paperTexture().padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val previewShape = RoundedCornerShape(18.dp)
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(previewShape).background(Color(0xFF34322E)).border(2.dp, Ink, previewShape),
        ) {
            if (granted && previewView != null) AndroidView(factory = { previewView }, Modifier.matchParentSize())
            else if (useCamera) Column(
                Modifier.align(Alignment.Center).padding(horizontal = 15.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("允许访问相机后即可拍摄", color = ColorWhite, textAlign = TextAlign.Center)
                Primary("授权相机", { permissions?.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) })
            }
            CameraAction("×", "关闭相机", Modifier.align(Alignment.TopStart).padding(7.dp), ColorWhite, onClick = back)
            if (!useCamera || camera?.cameraInfo?.hasFlashUnit() == true) CameraAction(
                if (torch) "ϟ" else "♢", "闪光灯", Modifier.align(Alignment.TopEnd).padding(7.dp), ColorWhite,
            ) {
                torch = !torch
                camera?.cameraControl?.enableTorch(torch)
            }
            if (!useCamera || camera != null) {
                if (recording == null && !finalizing) {
                    Text(if (count > 0) count.toString() else time, Modifier.align(Alignment.Center), color = ColorWhite, fontSize = 37.sp, fontWeight = FontWeight.Medium)
                } else {
                    val seconds = if (finalizing) SukiLogDurationMillis / 1_000 else durationNanos / 1_000_000_000L
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(top = 12.dp).clip(CircleShape)
                            .background(Color(0xDDFFF6E7)).border(1.dp, Color(0xFF785442), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFD65C52)))
                        Text(
                            String.format(Locale.ROOT, "00:%02d / 00:03", seconds.coerceAtMost(3L)),
                            color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { contentDescription = "已录像 ${seconds} 秒" },
                        )
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(CircleShape).background(Color(0x66000000)).padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val zoomState = camera?.cameraInfo?.zoomState?.value
                    val maxZoomRatio = if (useCamera) zoomState?.maxZoomRatio ?: 1f else 5f
                    for (ratio in listOf(1f, 2f, 3.5f, 5f).filter { it <= maxZoomRatio }) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(if (ratio == zoom) Color(0x66000000) else Color.Transparent)
                                .press({ camera?.cameraControl?.setZoomRatio(ratio); zoom = ratio }, !busy),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (ratio == 3.5f) "3.5" else "${ratio.toInt()}×", color = if (zoom == ratio) Gold else ColorWhite, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = Color(0xFF9B3B2E), fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CameraAction(if (countdown) "3秒" else "◴", "定时拍摄", enabled = !busy) { countdown = !countdown }
            Box(
                Modifier.size(73.dp).clip(CircleShape).border(2.dp, Ink, CircleShape)
                    .press({
                        if (countdown) count = 3
                        else start()
                    }, video != null && !busy)
                    .semantics { contentDescription = if (recording == null) "开始录像" else "正在录制，3 秒后自动结束" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(if (recording == null) 59.dp else 43.dp).clip(CircleShape).background(shutter))
            }
            CameraAction("↻", "切换镜头", enabled = (!useCamera || hasBoth) && !busy) { front = !front }
        }
    }
}

@Preview(name = "拍摄", widthDp = 360, heightDp = 780)
@Composable
private fun CaptureScreenPreview() = SukiTheme {
    CaptureContent(makeFile = { error("预览不会创建录像文件") }, back = {}, ready = {}, useCamera = false)
}

@Composable
private fun CameraAction(
    symbol: String, label: String, modifier: Modifier = Modifier, color: Color = Ink,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    Box(modifier.size(48.dp).clip(CircleShape).press(onClick, enabled).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(symbol, color = if (enabled) color else Muted, fontSize = if (symbol.length == 1) 27.sp else 14.sp)
    }
}
