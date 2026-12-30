package com.suki.diary

import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class DailyVideoClips(val names: List<String>, val fromCache: Boolean)

@Composable
internal fun VideoDownloadScreen(
    date: LocalDate,
    active: Boolean,
    back: () -> Unit,
    loadClips: suspend () -> DailyVideoClips,
    prepareClip: suspend (String) -> File,
    notify: (String) -> Unit,
    showSample: Boolean = false,
) {
    val sample = showSample && LocalInspectionMode.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val load by rememberUpdatedState(loadClips)
    val prepare by rememberUpdatedState(prepareClip)
    var attempt by remember(date) { mutableIntStateOf(0) }
    var preview by remember(date, attempt) { mutableStateOf<File?>(null) }
    var clipCount by remember(date, attempt, sample) { mutableIntStateOf(if (sample) 3 else 0) }
    var fromCache by remember(date, attempt) { mutableStateOf(false) }
    var progress by remember(date, attempt) { mutableStateOf("正在读取当天记录…") }
    var failure by remember(date, attempt) { mutableStateOf<String?>(null) }
    var saving by remember(preview) { mutableStateOf(false) }
    var saved by remember(preview) { mutableStateOf(false) }

    LaunchedEffect(date, active, attempt) {
        if (!active) return@LaunchedEffect
        val output = File(context.cacheDir, "sukilog-day-${UUID.randomUUID()}.mp4")
        var errorMessage = "读取当天记录失败，请重试"
        try {
            val sources = load()
            val clips = sources.names
            fromCache = sources.fromCache
            if (clips.isEmpty()) {
                failure = if (fromCache) "这一天没有已缓存的视频" else "这一天还没有打卡视频"
                return@LaunchedEffect
            }
            clipCount = clips.size
            errorMessage = "有视频暂时无法读取，请重试"
            val inputs = clips.mapIndexed { index, name ->
                progress = "正在准备视频 ${index + 1}/${clips.size}…"
                prepare(name)
            }
            progress = "正在合成视频…"
            errorMessage = "视频合成失败，请重试"
            exportDailyVideos(context, inputs, output)
            if (!withContext(Dispatchers.IO) { output.isFile && output.length() >= 16 }) {
                throw IOException("合成文件为空")
            }
            preview = output
            awaitCancellation()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failure = errorMessage
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { output.delete() }
        }
    }

    fun writeVideo(file: File) {
        scope.launch {
            try {
                saved = writeToGallery(context, GalleryWrite.Clip(file)) != null
                notify(if (saved) "已保存到相册" else "保存失败，请重试")
            } finally {
                saving = false
            }
        }
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val file = preview
        if (allowed && active && saving && file != null) {
            writeVideo(file)
        } else if (saving) {
            saving = false
            if (!allowed) notify("请授权后再保存到相册")
        }
    }
    BackHandler(enabled = active && saving) { }

    Column(Modifier.fillMaxSize()) {
        SukiPageHeader("视频下载", back = { if (!saving) back() })
        Column(
            Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 5.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().logPanel(17.dp, 4.dp).padding(horizontal = 15.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(logDateText(date), color = LogInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (clipCount > 0) {
                    val count = if (fromCache) "缓存 · ${clipCount} 段视频" else "${clipCount} 段视频"
                    Text(count, color = LogMuted, fontSize = 13.sp)
                }
            }
            val file = preview
            if (file != null || sample) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    val width = minOf(maxWidth, maxHeight * PortraitVideoFrameRatio)
                    Box(Modifier.width(width).aspectRatio(PortraitVideoFrameRatio).clip(RoundedCornerShape(22.dp))) {
                        VideoPreview(
                            file = file, active = active, failed = { notify("这段视频暂时无法播放") },
                            startPlaying = !sample, rotatePortrait = false, localPortraitCover = !sample,
                            showProgress = true, showPlayIcon = true, shadeCover = false,
                        ) {
                            if (sample) Image(
                                painterResource(R.drawable.sk_pet_portrait), "示例视频封面",
                                Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().weight(1f).logPanel(22.dp, 4.dp), contentAlignment = Alignment.Center) {
                    val message = failure
                    Column(
                        Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (message == null) {
                            CircularProgressIndicator(Modifier.size(28.dp), color = LogOrange, strokeWidth = 3.dp)
                        }
                        Text(message ?: progress, color = LogMuted, textAlign = TextAlign.Center)
                        if (message != null) Primary("重新合成", { attempt++ }, quiet = true)
                    }
                }
            }
            CompositionLocalProvider(LocalPeachControls provides true) {
                Primary(
                    when {
                        saving -> "正在保存…"
                        saved -> "已保存到相册"
                        else -> "下载到相册"
                    },
                    onClick = {
                        if (file != null && !saving && !saved) {
                            saving = true
                            if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            } else writeVideo(file)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = sample || active && file != null && !saving && !saved,
                )
            }
        }
    }
}
