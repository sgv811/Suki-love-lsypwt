package com.suki.diary

import androidx.compose.ui.platform.LocalInspectionMode

import android.view.Gravity
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

private val VideoCardShape = RoundedCornerShape(22.dp)
private val VideoCardShadow = Color(0xFFAF8D79)
private val VideoCaptionStyle = TextStyle(shadow = Shadow(Color(0xCC2B211C), Offset(0f, 1f), blurRadius = 6f))

@Composable
internal fun LogVideoCard(
    name: String,
    title: String,
    entry: Entry?,
    capture: (() -> Unit)? = null,
    more: (() -> Unit)? = null,
    playbackAction: Pair<String, () -> Unit>? = null,
    playbackEnabled: Boolean = true,
    avatar: Bitmap? = null,
    video: @Composable BoxScope.() -> Unit = {},
) {
    val foreground = if (entry == null) LogInk else ColorWhite
    val playbackModifier = if (playbackAction == null) Modifier else {
        val (label, action) = playbackAction
        Modifier.clickable(
            interactionSource = null, indication = null, enabled = playbackEnabled,
            role = Role.Button, onClickLabel = label, onClick = action,
        )
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(VideoFrameRatio)
            .shadow(7.dp, VideoCardShape, clip = false, ambientColor = VideoCardShadow, spotColor = VideoCardShadow)
            .clip(VideoCardShape)
            .background(if (entry == null) Color(0xFFFFF5EB) else Color(0xFF282421))
            .border(1.dp, ColorWhite.copy(alpha = .72f), VideoCardShape).then(playbackModifier),
    ) {
        if (entry != null) {
            video()
            Sticker(entry.mood.stickerId(), Modifier.align(Alignment.TopEnd).padding(11.dp).size(25.dp), entry.mood.title)
        }
        Row(
            Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp, end = 48.dp)
                .clip(CircleShape).background(if (entry == null) LogPeach else Color.Transparent)
                .padding(start = 3.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarThumbnail(avatar, Modifier.size(24.dp))
            Text(name, color = foreground, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 45.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                title, color = foreground, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                style = if (entry == null) TextStyle.Default else VideoCaptionStyle,
            )
            if (entry != null) {
                Text(
                    entry.note.ifBlank { entry.mood.title },
                    color = ColorWhite, fontSize = 12.sp, lineHeight = 16.sp, style = VideoCaptionStyle,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            } else if (capture != null) {
                Row(
                    Modifier.heightIn(min = 44.dp).clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(LogGradientStart, LogGradientEnd)))
                        .press(capture).padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LogIcon(R.drawable.log_camera, ColorWhite, Modifier.size(20.dp))
                    Text("开始拍摄", color = ColorWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Text("暂无记录", color = LogMuted, fontSize = 13.sp)
            }
        }
        if (entry != null && more != null) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(48.dp).press(more, showIndication = false)
                    .semantics { contentDescription = "${name}的视频选项" },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(20.dp, 5.dp)) {
                    repeat(3) { index ->
                        drawCircle(ColorWhite, radius = 1.6.dp.toPx(),
                            center = Offset(size.width * (index + 1) / 4, size.height / 2))
                    }
                }
            }
        }
    }
}

@Composable
internal fun RetakeVideoDialog(dismiss: () -> Unit, confirm: () -> Unit) {
    SukiDialog("重新拍摄", dismiss, button = "打开相机", cancelLabel = "取消", confirm = confirm) {
        Text("新视频发布成功后会替换这个节点里你的原视频。")
    }
}

@Composable
internal fun DeleteVideoDialog(hasPublishedVideo: Boolean, dismiss: () -> Unit, confirm: () -> Unit) {
    SukiDialog("删除视频", dismiss, button = "删除", cancelLabel = "取消", confirm = confirm) {
        Text(if (hasPublishedVideo) "确定删除这个时间节点里你的待同步视频和已发布的视频？"
            else "确定删除你在这个时间节点的视频？")
    }
}

@Composable
internal fun ReplaceVideoDialog(existing: Entry?, dismiss: () -> Unit, confirm: () -> Unit) {
    SukiDialog("替换此节点", dismiss, button = "确认替换", cancelLabel = "取消", confirm = confirm) {
        Text(existing?.let { "当前已发布 ${it.time} · ${it.mood.title}。替换后将显示本机草稿的视频。" }
            ?: "确认用本机草稿替换这个节点中的记录。")
    }
}

@Composable
internal fun LogVideoOptions(dismiss: () -> Unit, options: @Composable ColumnScope.() -> Unit) {
    if (LocalInspectionMode.current) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            LogVideoOptionsContent(dismiss, options)
        }
        return
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.setGravity(Gravity.BOTTOM)
            window?.setDimAmount(.44f)
            onDispose { }
        }
        LogVideoOptionsContent(dismiss, options)
    }
}

@Composable
private fun LogVideoOptionsContent(dismiss: () -> Unit, options: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(VideoCardShape).background(Color(0xFFF0ECE7)),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            content = options,
        )
        Box(Modifier.clip(VideoCardShape)) { LogVideoOption("取消", click = dismiss) }
    }
}

@Composable
internal fun LogVideoOption(label: String, enabled: Boolean = true, destructive: Boolean = false, click: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().background(ColorWhite).press(click, enabled)
            .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        val color = when {
            !enabled -> LogMuted
            destructive -> Color(0xFFCC3E43)
            else -> LogInk
        }
        Text(label, color = color, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}
