package com.suki.diary

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val CardShape = RoundedCornerShape(17.dp)
private val DateText: (LocalDate) -> String = { "${it.year}年${it.monthValue}月${it.dayOfMonth}日" }

@Composable
fun LogScreen(
    days: Map<LocalDate, Day>, preferences: SukiSettings, clipFile: (String) -> File?, day: LocalDate,
    back: () -> Unit, openCalendar: () -> Unit,
    settings: () -> Unit, export: () -> Unit, open: (Person) -> Unit, more: (Person) -> Unit,
    calendar: Boolean, dismissCalendar: () -> Unit, onDate: (LocalDate) -> Unit, playbackError: () -> Unit,
    allowPlayback: Boolean = true,
    calendarDays: Map<LocalDate, Day> = days,
    onMonth: (YearMonth) -> Unit = {},
    recordDate: LocalDate = LocalDate.now(),
    allowPartnerRecording: Boolean = true,
    exportReady: Boolean? = null,
    loadMissing: (suspend (File) -> Unit)? = null,
) {
    val entry = days[day] ?: Day()
    val openMonth by rememberUpdatedState(openCalendar)
    val closeMonth by rememberUpdatedState(dismissCalendar)
    Column(Modifier.fillMaxSize().background(ColorWhite)) {
        LogHeader(back, settings, export, exportReady ?: (entry.me != null && entry.partner != null))
        Column(
            Modifier.fillMaxSize().pointerInput(calendar) {
                val threshold = 36.dp.toPx()
                var displacement = 0f
                detectVerticalDragGestures(
                    onDragStart = { displacement = 0f },
                    onDragEnd = {
                        if (!calendar && displacement >= threshold) openMonth()
                        if (calendar && displacement <= -threshold) closeMonth()
                    },
                ) { _, delta -> displacement += delta }
            }.padding(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.heightIn(min = 53.dp).clip(RoundedCornerShape(24.dp))
                    .press(if (calendar) dismissCalendar else openCalendar).padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(DateText(day), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                val turn = animateFloatAsState(if (calendar) 180f else 0f, spring(), label = "calendar arrow")
                Text("▾", color = Ink, modifier = Modifier.graphicsLayer { rotationZ = turn.value })
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AnimatedContent(day, Modifier.fillMaxSize(), label = "daily entries", transitionSpec = {
                    val direction = if (targetState >= initialState) 1 else -1
                    (fadeIn(tween(190)) + slideInHorizontally(tween(230)) { direction * it / 10 })
                        .togetherWith(fadeOut(tween(130)) + slideOutHorizontally(tween(180)) { -direction * it / 12 })
                }) { date ->
                    val value = days[date] ?: Day()
                    val cards = if (preferences.partnerFirst) listOf(Person.Partner, Person.Me) else listOf(Person.Me, Person.Partner)
                    var selectedPlayer by remember(date) { mutableStateOf<Person?>(null) }
                    Column(Modifier.fillMaxSize().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (value.me != null) {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Sticker(value.me.mood.stickerId(), Modifier.size(24.dp), value.me.mood.title)
                                Spacer(Modifier.size(18.dp, 3.dp).clip(RoundedCornerShape(3.dp)).background(Gold))
                            }
                        }
                        LandscapeCard(Modifier.weight(1f)) {
                            val person = cards.first()
                            EntryCard(
                                person, value.entry(person), clipFile, preferences.show24Hours, open, more,
                                allowPlayback && !calendar && date == day && selectedPlayer == person,
                                onPlay = { selectedPlayer = person }, failed = playbackError,
                                recordable = date == recordDate && (person == Person.Me || allowPartnerRecording),
                                loadMissing = loadMissing,
                            )
                        }
                        LandscapeCard(Modifier.weight(1f)) { PetCard(Modifier.matchParentSize()) }
                        LandscapeCard(Modifier.weight(1f)) {
                            val person = cards.last()
                            EntryCard(
                                person, value.entry(person), clipFile, preferences.show24Hours, open, more,
                                allowPlayback && !calendar && date == day && selectedPlayer == person,
                                onPlay = { selectedPlayer = person }, failed = playbackError,
                                recordable = date == recordDate && (person == Person.Me || allowPartnerRecording),
                                loadMissing = loadMissing,
                            )
                        }
                    }
                }
                if (calendar) {
                    Spacer(
                        Modifier.matchParentSize().background(Color(0x18281910))
                            .clickable(indication = null, interactionSource = null, onClick = dismissCalendar)
                            .semantics { contentDescription = "收起日历" },
                    )
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = calendar,
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    enter = expandVertically(tween(285), expandFrom = Alignment.Top) +
                        slideInVertically(tween(285)) { -it / 5 } + fadeIn(tween(170)),
                    exit = shrinkVertically(tween(230), shrinkTowards = Alignment.Top) +
                        slideOutVertically(tween(230)) { -it / 5 } + fadeOut(tween(160)),
                ) {
                    CalendarMonthGrid(day, calendarDays, onDate, onMonth)
                }
            }
        }
    }
}

@Composable
private fun LogHeader(back: () -> Unit, settings: () -> Unit, export: () -> Unit, ready: Boolean) {
    Row(Modifier.fillMaxWidth().height(59.dp).background(Paper).paperTexture(), verticalAlignment = Alignment.CenterVertically) {
        BackButton(back)
        Sticker(R.drawable.sk_wordmark, Modifier.size(82.dp, 32.dp), "SukiLog")
        Spacer(Modifier.weight(1f))
        if (ready) StickerButton(R.drawable.sk_download, "下载分享", onClick = export)
        else Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            Sticker(R.drawable.sk_download, Modifier.size(26.dp).graphicsLayer { alpha = .35f }, "双方拍摄后可下载分享")
        }
        StickerButton(R.drawable.sk_settings, "设置", onClick = settings)
    }
}

@Composable
fun CalendarMonthGrid(selected: LocalDate, days: Map<LocalDate, Day>, choose: (LocalDate) -> Unit, onMonth: (YearMonth) -> Unit) {
    var value by rememberSaveable { mutableStateOf(YearMonth.from(selected).toString()) }
    val month = YearMonth.parse(value)
    LaunchedEffect(month) { onMonth(month) }
    val startingWeekday = month.atDay(1).dayOfWeek.value - 1
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(Color(0xFFFFFBF2)).paperTexture()
            .border(1.3.dp, Color(0xFFD3A879), CardShape)
            .pointerInput(month) {
                val threshold = 40.dp.toPx()
                var displacement = 0f
                detectHorizontalDragGestures(
                    onDragStart = { displacement = 0f },
                    onHorizontalDrag = { _, distance -> displacement += distance },
                    onDragEnd = {
                        when {
                            displacement <= -threshold -> value = month.plusMonths(1).toString()
                            displacement >= threshold -> value = month.minusMonths(1).toString()
                        }
                    },
                )
            }
            .padding(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).press({ value = month.minusMonths(1).toString() }), contentAlignment = Alignment.Center) { Text("‹", fontSize = 23.sp) }
            Text("${month.year}年${month.monthValue}月", fontWeight = FontWeight.SemiBold)
            Box(Modifier.size(44.dp).clip(CircleShape).press({ value = month.plusMonths(1).toString() }), contentAlignment = Alignment.Center) { Text("›", fontSize = 23.sp) }
        }
        Row(Modifier.fillMaxWidth()) {
            "一二三四五六日".forEach { Text(it.toString(), Modifier.weight(1f).padding(vertical = 4.dp), color = Muted, textAlign = TextAlign.Center, fontSize = 12.sp) }
        }
        repeat((startingWeekday + month.lengthOfMonth() + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { weekday ->
                    val number = week * 7 + weekday - startingWeekday + 1
                    if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(43.dp))
                    else {
                        val date = month.atDay(number)
                        val record = days[date]
                        Column(
                            Modifier.weight(1f).heightIn(min = 43.dp).padding(1.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (date == selected) Gold else Color.Transparent).press({ choose(date) }),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Text(number.toString(), color = Ink, fontSize = 13.sp, fontWeight = if (date == selected) FontWeight.Bold else FontWeight.Normal)
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                for ((mood, label) in listOf(record?.me?.mood to "我", record?.partner?.mood to "对方")) {
                                    if (mood != null) Sticker(mood.stickerId(), Modifier.size(10.dp), "$label ${mood.title}")
                                    else Spacer(Modifier.size(10.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeCard(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth, maxHeight * VideoFrameRatio)
        Box(Modifier.width(width).aspectRatio(VideoFrameRatio).clip(CardShape), content = content)
    }
}

@Composable
private fun BoxScope.EntryCard(
    person: Person, entry: Entry?, clipFile: (String) -> File?, show24Hours: Boolean,
    open: (Person) -> Unit, more: (Person) -> Unit, active: Boolean, onPlay: () -> Unit, failed: () -> Unit,
    recordable: Boolean, loadMissing: (suspend (File) -> Unit)?,
) {
    if (entry == null) {
        Box(
            Modifier.matchParentSize().background(Color(0xFFFFF3E2))
                .border(1.dp, PaleGold, CardShape).press({ open(person) }, recordable),
        ) {
            PersonLabel(person, Modifier.align(Alignment.TopStart).padding(10.dp), Ink)
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (recordable) Sticker(R.drawable.sk_camera, Modifier.size(43.dp, 32.dp))
                Text(
                    if (!recordable) "当天暂无记录" else if (person == Person.Me) "拍摄今天的 SukiLog" else "录制对方样片",
                    color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
                if (recordable && person == Person.Partner) Text("本地预览", color = Muted, fontSize = 11.sp)
            }
        }
        return
    }
    VideoPreview(file = clipFile(entry.clip), active = active, onPlay = onPlay, failed = failed, loadMissing = loadMissing) {
        PersonLabel(person, Modifier.align(Alignment.TopStart).padding(10.dp), ColorWhite)
        Sticker(entry.mood.stickerId(), Modifier.align(Alignment.TopEnd).padding(12.dp).size(28.dp), entry.mood.title)
        RecordCaption(entry, show24Hours, Modifier.align(Alignment.Center))
    }
    VideoControl("${person.title}的记录选项", "⋯", Modifier.align(Alignment.BottomEnd).padding(4.dp), diameter = 29.dp) { more(person) }
}

@Composable
private fun PersonLabel(person: Person, modifier: Modifier, color: Color) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(person.title, if (person == Person.Me) Gold else Color(0xFFF8C7CF))
        Text(person.title, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RecordCaption(entry: Entry, hours24: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(entry.displayTime(hours24), color = ColorWhite, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
        if (entry.note.isNotBlank()) {
            Text(entry.note, color = ColorWhite, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PetCard(modifier: Modifier) {
    Box(modifier.fillMaxWidth().clip(CardShape).background(
        Brush.verticalGradient(listOf(Color(0xFFA5AEAA), Color(0xFFAFB58E))),
    )) {
        Row(Modifier.align(Alignment.TopStart).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Mascot(Modifier.size(33.dp))
            Text("小suki", color = ColorWhite, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Mascot(Modifier.size(82.dp).graphicsLayer { alpha = .74f }, sleepy = true)
            Text("小 Suki 的 vlog 画面", color = ColorWhite, fontSize = 13.sp)
        }
    }
}

@Composable
fun MoodScreen(
    file: File?, previous: Entry?, back: () -> Unit, download: () -> Unit, playbackError: () -> Unit,
    loadMissing: (suspend (File) -> Unit)? = null, save: (Mood, String) -> Unit,
) {
    var mood by rememberSaveable(file?.name) { mutableStateOf((previous?.mood ?: Mood.Calm).name) }
    var note by rememberSaveable(file?.name) { mutableStateOf(previous?.note.orEmpty()) }
    var muted by rememberSaveable(file?.name) { mutableStateOf(false) }
    val time = remember(file?.name) { previous?.time ?: LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) }
    Column(Modifier.fillMaxSize().background(ColorWhite)) {
        Bar("SukiLog", back)
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 560.dp
        val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val needsScroll = keyboardOpen || maxHeight < 380.dp
        val previewWidth = minOf(maxWidth - 28.dp, maxHeight * (if (compact) .35f else .38f) * VideoFrameRatio)
        Column(
            Modifier.fillMaxSize().then(if (needsScroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 14.dp, vertical = if (compact) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 13.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.width(previewWidth).aspectRatio(VideoFrameRatio).clip(CardShape)) {
                VideoPreview(file, muted, failed = playbackError, loadMissing = loadMissing) {
                    Text(time, Modifier.align(Alignment.Center), color = ColorWhite, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                }
                VideoControl(if (muted) "开启声音" else "关闭声音", if (muted) "静音" else "声音", Modifier.align(Alignment.BottomStart).padding(6.dp)) { muted = !muted }
                if (file != null) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(42.dp).clip(CircleShape).background(Paper.copy(alpha = .9f)), contentAlignment = Alignment.Center) {
                        StickerButton(R.drawable.sk_download, "保存原片", onClick = download)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("你现在心情怎么样？", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Spacer(Modifier.width(124.dp).height(2.dp).clip(CircleShape).background(Gold))
            }
            Mood.entries.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { value -> MoodTile(value, value.name == mood, Modifier.weight(1f), compact) { mood = value.name } }
                }
            }
            SukiField(note, { note = it.take(80) }, "写一句今天的心情（选填）", singleLine = false)
            Primary("保存编辑", { save(Mood.valueOf(mood), note) }, Modifier.fillMaxWidth(.83f), enabled = file != null)
        }
        }
    }
}

@Composable
private fun MoodTile(mood: Mood, selected: Boolean, modifier: Modifier, compact: Boolean, click: () -> Unit) {
    val scale = animateFloatAsState(if (selected) 1.11f else 1f, spring(dampingRatio = .46f, stiffness = 440f), label = "mood selection")
    val color by animateColorAsState(if (selected) Color(0xFFFFF5E3) else ColorWhite, label = "mood tint")
    Column(
        modifier.heightIn(min = if (compact) 56.dp else 76.dp).clip(CardShape).background(color)
            .border(if (selected) 2.dp else 1.dp, if (selected) Gold else PaleGold, CardShape)
            .press(click).padding(vertical = if (compact) 3.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Sticker(mood.stickerId(), Modifier.size(if (compact) 31.dp else 41.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value })
        Text(mood.title, color = Ink, fontSize = 12.sp)
    }
}

@Composable
fun ExportScreen(
    date: LocalDate, day: Day, clipFile: (String) -> File?, show24Hours: Boolean,
    back: () -> Unit, playbackError: () -> Unit, preparePreview: (suspend () -> File)? = null,
    exporting: Boolean = false, export: () -> Unit,
) {
    var previewRequested by remember(date, day) { mutableStateOf(false) }
    var previewFile by remember(date, day) { mutableStateOf<File?>(null) }
    val renderPreview by rememberUpdatedState(preparePreview)
    val onPlaybackError by rememberUpdatedState(playbackError)
    LaunchedEffect(date, day, previewRequested) {
        if (!previewRequested) return@LaunchedEffect
        val render = renderPreview ?: return@LaunchedEffect
        val file = try {
            render()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            previewRequested = false
            onPlaybackError()
            return@LaunchedEffect
        }
        try {
            previewFile = file
            awaitCancellation()
        } finally {
            file.delete()
        }
    }
    val preparing = previewRequested && previewFile == null
    Column(Modifier.fillMaxSize().background(Paper).paperTexture(grid = true)) {
        Bar("下载分享", back)
        Column(
            Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(17.dp),
        ) {
            val mine = day.me
            val other = day.partner
            if (mine != null && other != null) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    val previewWidth = minOf(maxWidth, maxHeight * (9f / 16))
                    Box(Modifier.width(previewWidth).aspectRatio(9f / 16).clip(CardShape).background(Color.Black)) {
                        val file = previewFile
                        if (file == null) {
                            CollageCover(mine, other, clipFile, show24Hours)
                            Box(
                                Modifier.matchParentSize()
                                    .press({ previewRequested = true }, preparePreview != null && !preparing && !exporting)
                                    .semantics { contentDescription = "播放视频拼图" },
                            )
                        } else {
                            VideoPreview(
                                file, active = !exporting, failed = playbackError,
                                startPlaying = true, rotatePortrait = false,
                            ) {
                                CollageCover(mine, other, clipFile, show24Hours)
                            }
                        }
                    }
                }
                Primary(
                    if (exporting) "正在合成…" else "导出 MP4",
                    export, Modifier.fillMaxWidth(.88f), enabled = !exporting && !preparing,
                )
            } else Text("双方都拍摄后即可导出", color = Muted)
        }
    }
}

@Composable
private fun BoxScope.CollageCover(
    mine: Entry, other: Entry, clipFile: (String) -> File?, show24Hours: Boolean,
) {
    Column(Modifier.align(Alignment.Center).fillMaxWidth()) {
        ExportPanel(Person.Me, mine, clipFile(mine.clip), show24Hours)
        Box(Modifier.fillMaxWidth().aspectRatio(VideoFrameRatio), contentAlignment = Alignment.Center) {
            Row(Modifier.align(Alignment.TopStart).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Mascot(Modifier.size(25.dp))
                Text("小suki", color = ColorWhite, fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(mine.displayTime(show24Hours), color = ColorWhite, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                Text("Zzz", color = Color(0xFF92C5E8), fontSize = 18.sp)
            }
        }
        ExportPanel(Person.Partner, other, clipFile(other.clip), show24Hours)
    }
}

@Composable
private fun ExportPanel(
    person: Person, entry: Entry, file: File?, show24Hours: Boolean,
) {
    Box(Modifier.fillMaxWidth().aspectRatio(VideoFrameRatio)) {
        VideoCover(file)
        PersonLabel(person, Modifier.align(Alignment.TopStart).padding(6.dp), ColorWhite)
        Sticker(entry.mood.stickerId(), Modifier.align(Alignment.TopEnd).padding(7.dp).size(21.dp), entry.mood.title)
        RecordCaption(entry, show24Hours, Modifier.align(Alignment.Center))
    }
}

@Composable
fun SettingsScreen(value: SukiSettings, change: (SukiSettings) -> Unit, back: () -> Unit) {
    var chooser by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val notificationsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) change(value.copy(pushReminder = true))
    }
    Column(Modifier.fillMaxSize().background(Paper)) {
        Bar("设置", back)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingChoice("Sukilog的顺序", if (value.partnerFirst) "对方、自己" else "自己、对方") { chooser = "order" }
            SettingSwitch("系统通知提醒", value.pushReminder) { enabled ->
                if (!enabled) change(value.copy(pushReminder = false))
                else if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else if (NotificationManagerCompat.from(context).areNotificationsEnabled()) change(value.copy(pushReminder = true))
            }
            SettingChoice("每日提醒时间", "%02d:%02d".format(value.reminderHour, value.reminderMinute)) {
                TimePickerDialog(context, { _, hour, minute -> change(value.copy(reminderHour = hour, reminderMinute = minute)) },
                    value.reminderHour, value.reminderMinute, true).show()
            }
            SettingSwitch("首页展示拍照入口", value.homeShortcut) { change(value.copy(homeShortcut = it)) }
            SettingChoice("Sukilog拍摄时间线", if (value.show24Hours) "24小时" else "12小时") { chooser = "clock" }
        }
    }
    if (chooser.isNotEmpty()) {
        val order = chooser == "order"
        SukiDialog(
            title = if (order) "Sukilog的顺序" else "Sukilog拍摄时间线",
            dismiss = { chooser = "" },
        ) {
            (if (order) listOf("自己、对方", "对方、自己") else listOf("24小时", "12小时")).forEachIndexed { index, label ->
                val selected = if (order) value.partnerFirst == (index == 1) else value.show24Hours == (index == 0)
                Primary(label, {
                    change(if (order) value.copy(partnerFirst = index == 1) else value.copy(show24Hours = index == 0))
                    chooser = ""
                }, Modifier.fillMaxWidth(), quiet = !selected)
            }
        }
    }
}

@Composable
private fun SettingChoice(label: String, detail: String, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(ColorWhite).press(click).heightIn(min = 62.dp).padding(15.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Ink, fontSize = 15.sp)
        if (detail.isNotEmpty()) Text("$detail  ›", color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, update: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(ColorWhite).heightIn(min = 62.dp).padding(horizontal = 15.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Ink, fontSize = 15.sp)
        SukiSwitch(checked, update)
    }
}

private val PreviewDay = Day(
    Entry(Mood.Happy, "今天一起出去走走", "17:00", ""),
    Entry(Mood.Calm, "", "17:04", ""),
)

@Preview(name = "SukiLog", widthDp = 360, heightDp = 780)
@Composable
private fun SukiLogPreview() = SukiLogPreviewContent(calendarOpen = false)

@Preview(name = "SukiLog · 日历", widthDp = 360, heightDp = 780)
@Composable
private fun SukiLogCalendarPreview() = SukiLogPreviewContent(calendarOpen = true)

@Composable
private fun SukiLogPreviewContent(calendarOpen: Boolean) = SukiTheme {
    val today = LocalDate.now()
    var day by remember { mutableStateOf(today) }
    var calendar by remember { mutableStateOf(calendarOpen) }
    val sample = remember {
        mapOf(
            today to PreviewDay,
            today.minusDays(1) to Day(me = Entry(Mood.Love, "一起看日落", "18:30", "")),
        )
    }
    LogScreen(
        days = sample, preferences = SukiSettings(), clipFile = { null }, day = day,
        back = {}, openCalendar = { calendar = true }, settings = {}, export = {}, open = {}, more = {},
        calendar = calendar, dismissCalendar = { calendar = false },
        onDate = { day = it; calendar = false }, playbackError = {}, allowPlayback = false,
    )
}

@Preview(name = "心情编辑", widthDp = 360, heightDp = 780)
@Composable
private fun MoodPreview() = SukiTheme {
    MoodScreen(file = null, previous = null, back = {}, download = {}, playbackError = {}, save = { _, _ -> })
}

@Preview(name = "设置", widthDp = 360, heightDp = 780)
@Composable
private fun SettingsPreview() = SukiTheme {
    var settings by remember { mutableStateOf(SukiSettings()) }
    SettingsScreen(settings, change = { settings = it }, back = {})
}

@Preview(name = "下载分享", widthDp = 360, heightDp = 780)
@Composable
private fun ExportScreenPreview() = SukiTheme {
    ExportScreen(
        date = LocalDate.now(), day = PreviewDay, clipFile = { null }, show24Hours = true,
        back = {}, playbackError = {}, export = {},
    )
}
