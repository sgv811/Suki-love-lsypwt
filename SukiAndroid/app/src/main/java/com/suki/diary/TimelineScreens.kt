package com.suki.diary

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val TileShape = RoundedCornerShape(12.dp)
private data class PlayingRecord(val slot: Int, val userId: Long, val clip: String)
internal class TimelineInsertion(val slots: List<Int>)

@Composable
internal fun TimelineBrowser(
    date: LocalDate,
    data: TimelineDay?,
    current: TimelineKey?,
    selected: Int?,
    insertion: TimelineInsertion?,
    userId: Long,
    draftRecords: Map<Int, TimelineRecord>,
    legacyCount: Int,
    playbackAllowed: Boolean,
    myName: String,
    avatarForRecord: (Person, Long?) -> Bitmap? = { _, _ -> null },
    all: Boolean,
    switchView: (Boolean) -> Unit,
    capture: (TimelineKey) -> Unit,
    edit: (TimelineVideoTarget) -> Unit,
    delete: (TimelineVideoDeletion) -> Unit,
    showLegacy: () -> Unit,
    file: (String) -> File?,
    cachedCover: (File) -> Bitmap?,
    loadCover: suspend (File, Boolean) -> Bitmap?,
    loadVideo: suspend (File) -> String,
    downloadVideo: suspend (File) -> File,
    networkAvailable: Boolean,
    loading: Boolean,
    failed: () -> Unit,
    retry: () -> Unit,
) {
    var previewed by remember(date, all, selected, data?.mode) { mutableStateOf<PlayingRecord?>(null) }
    var playRequested by remember(date, all, selected, data?.mode) { mutableStateOf(false) }
    LaunchedEffect(playbackAllowed) {
        if (!playbackAllowed) playRequested = false
    }
    var menu by remember(date, all, selected, playbackAllowed, data?.mode) { mutableStateOf<PlayingRecord?>(null) }
    val list = rememberLazyListState()
    val occupied = data?.records.orEmpty().mapTo(draftRecords.keys.toMutableSet()) { it.slot }
    val available = data?.slots.orEmpty().filter { it.index in occupied }
    val visible = if (all) {
        val recent = insertion?.slots.orEmpty()
        recent.mapNotNull { index -> available.firstOrNull { it.index == index } } + available.filterNot { it.index in recent }
    } else data?.slots.orEmpty().filter { it.index == selected }
    var timeMenu by remember(date, all, playbackAllowed, available.isNotEmpty()) { mutableStateOf(false) }
    val timeButtonWidth = 88.dp
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.weight(1f).logPanel(17.dp, 6.dp).padding(horizontal = 4.dp)) {
                SlidingSelectionIndicator(if (all) 1 else 0, 2, Color(0xFFFF9856), LogGradientEnd, wide = true)
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    TimelineOption("按时间点查看", !all, Modifier.weight(1f), activeColor = ColorWhite) { switchView(false) }
                    TimelineOption("当天全部", all, Modifier.weight(1f), activeColor = ColorWhite) { switchView(true) }
                }
            }
            if (all && available.isNotEmpty()) {
                Box(Modifier.width(timeButtonWidth)) {
                    FloatingOptionMenu(
                        rowHeight = 34.dp,
                        alignEnd = true,
                        expanded = timeMenu && playbackAllowed,
                        options = available.map { it.label },
                        dismiss = { timeMenu = false },
                        choose = { choice ->
                            timeMenu = false
                            val slot = available[choice]
                            val index = visible.indexOfFirst { it.index == slot.index }
                            if (index >= 0) {
                                previewed = null
                                list.requestScrollToItem(index)
                            }
                        },
                        focusable = true,
                    ) {
                        DropdownTrigger("时间点", timeMenu, { timeMenu = !timeMenu }, Modifier.fillMaxWidth(),
                            enabled = playbackAllowed)
                    }
                }
            } else {
                Spacer(Modifier.width(timeButtonWidth))
            }
        }
        if (data == null) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loading) LoadingPlaceholder()
                else {
                    Text("当天时间线暂不可用", color = LogMuted)
                    Primary("重新加载", retry, Modifier.fillMaxWidth(), quiet = true)
                }
                if (legacyCount > 0) Primary("原每日记录", showLegacy, Modifier.fillMaxWidth(), quiet = true)
            }
            return
        }
        if (!all && selected == null) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("正在定位当前拍摄时间点", color = LogMuted)
                Primary("重新加载", retry, Modifier.fillMaxWidth(), quiet = true)
                if (legacyCount > 0) Primary("原每日记录", showLegacy, Modifier.fillMaxWidth(), quiet = true)
            }
            return
        }
        val details = rememberLazyListState()
        LaunchedEffect(all, selected) { if (!all) details.scrollToItem(0) }
        LaunchedEffect(insertion, all) {
            if (all && insertion != null) list.requestScrollToItem(0)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = if (all) list else details,
            contentPadding = PaddingValues(start = 11.dp, end = 11.dp, top = 16.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(visible, key = { it.index }) { slot ->
                val slotKey = TimelineKey(date, slot.index, data.layoutVersion)
                val entries = data.records.filter { it.slot == slot.index }
                val mine = entries.firstOrNull { it.userId == userId }
                val partner = entries.firstOrNull { it.userId != userId }
                val draft = draftRecords[slot.index]
                Column(
                    Modifier.fillMaxWidth().animateItem(fadeInSpec = tween(260)),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    listOf(Person.Me to (draft ?: mine), Person.Partner to partner).forEach { (person, record) ->
                        key(person, record?.media?.clip) {
                            val isMine = person == Person.Me
                            val canCapture = isMine && slotKey == current
                            val name = record?.nickname?.takeIf { it.isNotBlank() } ?: if (isMine) myName else person.title
                            val label = if (record?.revision == 0L) "$name · 待同步" else name
                            val id = record?.let { PlayingRecord(slot.index, it.userId, it.media.clip) }
                            val opened = id != null && previewed == id
                            TimelineVideo(
                                label, slot.label, record, avatarForRecord(person, record?.userId),
                                opened = opened, active = opened && playRequested && playbackAllowed, canPlay = playbackAllowed,
                                toggle = {
                                    if (opened && playRequested) {
                                        previewed = null
                                        playRequested = false
                                    } else {
                                        previewed = id
                                        playRequested = true
                                    }
                                },
                                close = { if (previewed == id) previewed = null },
                                more = if (isMine && playbackAllowed) {
                                    {
                                        previewed = null
                                        menu = id
                                    }
                                } else null,
                                capture = if (canCapture) ({ capture(slotKey) }) else null,
                                file = file, cachedCover = cachedCover, loadCover = loadCover, loadVideo = loadVideo,
                                downloadVideo = downloadVideo, failed = failed,
                                networkAvailable = networkAvailable,
                            )
                            if (playbackAllowed && isMine && record != null && id == menu) {
                                val target = TimelineVideoTarget(slotKey, record.media.clip, record.revision)
                                LogVideoOptions(dismiss = { menu = null }) {
                                    LogVideoOption("编辑") {
                                        menu = null
                                        edit(target)
                                    }
                                    LogVideoOption("重新拍摄", enabled = canCapture) {
                                        menu = null
                                        capture(slotKey)
                                    }
                                    LogVideoOption("删除", destructive = true) {
                                        menu = null
                                        val previous = mine?.takeIf { it.media.clip != target.clip }?.let {
                                            TimelineVideoTarget(slotKey, it.media.clip, it.revision)
                                        }
                                        delete(TimelineVideoDeletion(target, previous))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (all && visible.isEmpty()) item { Text("当天暂无时间线记录", color = Muted, modifier = Modifier.padding(12.dp)) }
            if (legacyCount > 0) item { Primary("原每日记录", showLegacy, Modifier.fillMaxWidth(), quiet = true) }
        }
    }
}

@Composable
private fun TimelineOption(
    text: String, active: Boolean, modifier: Modifier,
    activeColor: Color = LogInk, press: () -> Unit,
) {
    val color by animateColorAsState(if (active) activeColor else LogControlInk, label = "timeline label")
    Box(
        modifier.heightIn(min = 44.dp).selectable(active, interactionSource = null, indication = null,
            role = Role.Tab, onClick = press),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, Modifier.padding(horizontal = 2.dp, vertical = 8.dp), color = color, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TimelineVideo(
    label: String, title: String, record: TimelineRecord?, avatar: Bitmap?, opened: Boolean, active: Boolean, canPlay: Boolean,
    toggle: () -> Unit, close: () -> Unit, more: (() -> Unit)?, capture: (() -> Unit)?,
    file: (String) -> File?,
    cachedCover: (File) -> Bitmap?,
    loadCover: suspend (File, Boolean) -> Bitmap?, loadVideo: suspend (File) -> String,
    downloadVideo: suspend (File) -> File, failed: () -> Unit,
    networkAvailable: Boolean,
) {
    if (record == null) {
        LogVideoCard(label, title, entry = null, capture = capture, avatar = avatar)
        return
    }
    val clip = file(record.media.clip)
    var bitmap by remember(clip) { mutableStateOf(clip?.let(cachedCover)) }
    LaunchedEffect(clip, record.hasThumbnail, networkAvailable) {
        val source = clip ?: return@LaunchedEffect
        if (bitmap != null) return@LaunchedEffect
        val loaded = try {
            loadCover(source, record.hasThumbnail && networkAvailable)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (loaded != null) bitmap = loaded
    }
    var source by remember(clip, opened) { mutableStateOf<Uri?>(null) }
    var downloadFirst by remember(clip, opened) { mutableStateOf(false) }
    LaunchedEffect(active, clip, downloadFirst, record.revision > 0) {
        if (active && clip != null && source == null) {
            try {
                val local = withContext(Dispatchers.IO) { clip.isFile && clip.length() >= 16 }
                source = when {
                    local -> Uri.fromFile(clip)
                    record.revision == 0L -> throw java.io.IOException("本机原片不存在")
                    downloadFirst -> Uri.fromFile(downloadVideo(clip))
                    else -> Uri.parse(loadVideo(clip))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!downloadFirst && record.revision > 0L) {
                    downloadFirst = true
                } else {
                    close()
                    failed()
                }
            }
        }
    }
    val playbackLabel = if (active) "停止播放${label}的视频" else "播放${label}的视频"
    val coverImage = remember(bitmap) { bitmap?.asLandscapeFrame(270f)?.asImageBitmap() }
    LogVideoCard(
        label, title, record.media, more = more, avatar = avatar,
        playbackAction = (playbackLabel to toggle).takeIf { clip != null }, playbackEnabled = canPlay,
    ) {
        val poster: @Composable BoxScope.() -> Unit = {
            coverImage?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
        }
        Box(Modifier.matchParentSize()) {
            poster()
            val playingSource = source
            if (opened && playingSource != null) {
                VideoPreview(
                    clip, active = active, failed = {
                        if (!downloadFirst && playingSource.scheme != "file") {
                            source = null
                            downloadFirst = true
                        } else {
                            close()
                            failed()
                        }
                    }, startPlaying = true,
                    rotatePortrait = true, portraitTurnDegrees = 270f, remoteSource = playingSource, loop = true, tapToToggle = false, shadeCover = false,
                    coverContent = poster,
                )
            } else if (active) {
                CircularProgressIndicator(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).size(20.dp),
                    color = ColorWhite, strokeWidth = 2.dp,
                )
            }
        }
    }
}

@Composable
internal fun TimelineSettingsScreen(
    settings: TimelineSettings?, now: Instant, busy: Boolean, back: () -> Unit,
    loading: Boolean, choose: (TimelineMode) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Paper)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(back)
            Text("拍摄时间线", fontWeight = FontWeight.SemiBold, color = Ink)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (settings == null) {
                if (loading) {
                    LoadingPlaceholder()
                    return
                }
                Text("时间线设置暂不可用", color = Muted)
            }
            else {
                Text("当前使用 ${settings.modeAt(now).label}", color = Ink)
                val pending = settings.pending
                val effective = settings.effectiveAt
                if (pending != null && effective != null && effective.isAfter(now)) {
                    val time = effective.atZone(settings.zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    Text("$time 切换为 ${pending.label}", color = Ink)
                }
            }
            Text("切换后第二天生效，双方共用同一时间线。24 小时模式从 00:00 生效，时间段模式从 06:00 生效。", color = Muted)
            TimelineMode.entries.forEach { mode ->
                val selectedMode = settings?.pending ?: settings?.modeAt(now)
                val selected = selectedMode == mode
                Column(Modifier.fillMaxWidth().clip(TileShape).background(if (selectedMode == mode) PaleGold else Color.White)
                    .press({ choose(mode) }, settings != null && !busy).semantics { this.selected = selected }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(mode.label, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (selected) "●" else "○", color = if (selected) Ink else Muted)
                    }
                    if (mode == TimelineMode.HOURLY) {
                        Text("每小时一个拍摄节点", color = Ink, fontWeight = FontWeight.Medium)
                        Text("从当天 00:00 到次日 00:00。时间线依次显示 00:00 至 23:00 的 24 个节点，每个节点收录该整点到该小时结束前的记录。可点任意小时查看双方视频，拍摄入口定位到当前小时。",
                            color = Muted, lineHeight = 23.sp)
                    } else {
                        Text("按六个生活时段拍摄", color = Ink, fontWeight = FontWeight.Medium)
                        Text("每天从 06:00 开始，到次日 05:59 结束。六个固定时段按日常作息归类视频，可直接点选早晨、上午、中午、下午、晚上或深夜，查看双方在该时段拍摄的内容。",
                            color = Muted, lineHeight = 23.sp)
                        Text("时间段划分", color = Ink, fontWeight = FontWeight.Medium)
                        listOf(
                            "早晨" to "06:00–08:59", "上午" to "09:00–11:59", "中午" to "12:00–13:59",
                            "下午" to "14:00–17:59", "晚上" to "18:00–21:59", "深夜" to "22:00–次日 05:59",
                        ).forEach { (name, range) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text(name, color = Ink)
                                Text(range, color = Muted)
                            }
                        }
                        Text("例如周二凌晨 02:00 拍摄的视频，通常归到周一的「深夜」。切换模式当日，以实际生效时间归档。",
                            color = Muted, fontSize = 13.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
    }
}
