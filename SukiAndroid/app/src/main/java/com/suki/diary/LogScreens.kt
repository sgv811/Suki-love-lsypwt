package com.suki.diary

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.Manifest
import android.graphics.Bitmap
import android.widget.EditText
import android.text.InputType
import android.net.Uri
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

internal fun logDateText(date: LocalDate) = "${date.year}年${date.monthValue}月${date.dayOfMonth}日"

@Composable
private fun DiarySyncProgress(transfer: DiaryTransfer) {
    val percent = transfer.percent
    TransferProgress(
        if (percent < 100) "正在上传 SukiLog 视频" else "正在确认并发布日记",
        percent.takeIf { it < 100 },
    )
}

@Composable
fun LogScreen(
    days: Map<LocalDate, Day>, clipFile: (String) -> File?, day: LocalDate,
    openCalendar: () -> Unit,
    downloadDay: () -> Unit, open: (Person) -> Unit, more: (Person) -> Unit,
    calendar: Boolean, dismissCalendar: () -> Unit, onDate: (LocalDate) -> Unit, playbackError: () -> Unit,
    allowPlayback: Boolean = true,
    calendarDays: Map<LocalDate, Day> = days,
    onMonth: (YearMonth) -> Unit = {},
    recordDate: LocalDate = LocalDate.now(),
    allowPartnerRecording: Boolean = true,
    transfer: DiaryTransfer? = null,
    uploadSuccess: Boolean = false,
    uploadError: String? = null,
    retryPending: (() -> Unit)? = null,
    pendingMessage: String = "记录已存到本机，等待同步",
    retryLabel: String = "立即同步",
    loadMissing: (suspend (File) -> Unit)? = null,
    loadThumbnail: (suspend (File) -> Bitmap?)? = null,
    recordedDates: Set<LocalDate> = emptySet(),
    refreshVideos: (suspend () -> Boolean)? = null,
    myName: String = Person.Me.title,
    avatarForPerson: (Person) -> Bitmap? = { null },
    timelineContent: (@Composable (Boolean) -> Unit)? = null,
) {
    val dateTransitionDistance = with(LocalDensity.current) { 12.dp.roundToPx() }
    val reveal = animateFloatAsState(
        if (calendar) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = 500f, visibilityThreshold = .002f),
        label = "calendar panel",
    )
    val panelVisible by remember(reveal) { derivedStateOf { reveal.value > 0f } }
    val panelExpanded by remember(reveal) { derivedStateOf { reveal.value >= .999f } }
    Column(Modifier.fillMaxSize()) {
        LogHeader(day, reveal, if (calendar) dismissCalendar else openCalendar, downloadDay, allowPlayback && !calendar && !panelVisible)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            SukiPullRefresh(
                contentKey = day,
                subject = "视频",
                enabled = refreshVideos != null && allowPlayback && !calendar && !panelVisible,
                refresh = { refreshVideos?.invoke() ?: false },
            ) {
                Column(Modifier.matchParentSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                        if (timelineContent != null) {
                            timelineContent(!calendar && !panelVisible)
                        } else AnimatedContent(day, Modifier.fillMaxSize().padding(horizontal = 14.dp), label = "daily entries", transitionSpec = {
                            val direction = if (targetState >= initialState) 1 else -1
                            pageTransition(direction, dateTransitionDistance).using(null)
                        }) { date ->
                            val value = days[date] ?: Day()
                            var selectedPlayer by remember(date) { mutableStateOf<Person?>(null) }
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                listOf(Person.Me, Person.Partner).forEach { person ->
                                    val entry = value.entry(person)
                                    val recordable = date == recordDate && (person == Person.Me || allowPartnerRecording)
                                    LogVideoCard(
                                        name = if (person == Person.Me) myName else person.title,
                                        title = entry?.displayTime(true) ?: "当天",
                                        entry = entry,
                                        avatar = avatarForPerson(person),
                                        capture = if (recordable) ({ open(person) }) else null,
                                        more = { more(person) },
                                    ) {
                                        if (entry != null) {
                                            VideoPreview(
                                                file = clipFile(entry.clip), rotatePortrait = false, localPortraitCover = true,
                                                active = allowPlayback && !calendar && !panelVisible && date == day && selectedPlayer == person,
                                                onPlay = { selectedPlayer = person }, failed = playbackError,
                                                loadMissing = loadMissing, loadThumbnail = loadThumbnail, loop = true, shadeCover = false,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp), contentAlignment = Alignment.Center) {
                    when {
                        transfer != null -> DiarySyncProgress(transfer)
                        uploadSuccess -> SukiNotice("上传成功，日记已发布", success = true)
                        uploadError != null -> SukiNotice(uploadError)
                        retryPending != null && !calendar && !panelVisible -> Row(
                            Modifier.padding(horizontal = 16.dp).widthIn(max = 400.dp)
                                .promptSurface(RoundedCornerShape(18.dp)).padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(pendingMessage, Modifier.weight(1f), color = Ink, fontSize = 13.sp)
                            TextButton(onClick = retryPending) { Text(retryLabel, color = LogOrange) }
                        }
                    }
                }
            }
            if (calendar || panelVisible) {
                Box(Modifier.matchParentSize().clipToBounds()) {
                    Spacer(
                        Modifier.matchParentSize()
                            .clickable(indication = null, interactionSource = null, onClick = dismissCalendar)
                            .semantics { contentDescription = "收起日历" },
                    )
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 14.dp)
                            .graphicsLayer { translationY = (reveal.value - 1f) * size.height },
                    ) {
                        CalendarMonthGrid(day, calendarDays, onDate, onMonth, calendar && panelExpanded, recordedDates)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogHeader(
    day: LocalDate, reveal: State<Float>, toggleCalendar: () -> Unit, downloadDay: () -> Unit, canDownload: Boolean,
) {
    Box(Modifier.fillMaxWidth().height(78.dp)) {
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 48.dp)
                .heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                .press(toggleCalendar, showIndication = false).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(logDateText(day), Modifier.weight(1f, fill = false), color = LogInk, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            LogIcon(R.drawable.log_chevron, LogInk, Modifier.size(18.dp).graphicsLayer { rotationZ = 180f * reveal.value })
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(44.dp)
            .press(downloadDay, enabled = canDownload, showIndication = false), contentAlignment = Alignment.Center) {
            Box(Modifier.size(36.dp).logPanel(14.dp, 5.dp), contentAlignment = Alignment.Center) {
                LogIcon(
                    R.drawable.log_daily_download, LogControlInk.copy(alpha = if (canDownload) 1f else .45f),
                    Modifier.size(24.dp), label = "合成并查看当天视频",
                )
            }
        }
    }
}

@Composable
private fun CalendarMonthGrid(
    selected: LocalDate, days: Map<LocalDate, Day>, choose: (LocalDate) -> Unit,
    onMonth: (YearMonth) -> Unit, expanded: Boolean, recordedDates: Set<LocalDate>,
) {
    val firstMonth = YearMonth.of(1, 1)
    val monthCount = 9999 * 12
    val selectedPage = ((selected.year - 1) * 12 + selected.monthValue - 1).coerceIn(0, monthCount - 1)
    val pager = rememberPagerState(initialPage = selectedPage) { monthCount }
    val scope = rememberCoroutineScope()
    val settledPage = pager.settledPage
    LaunchedEffect(settledPage, expanded) {
        if (expanded) onMonth(firstMonth.plusMonths(settledPage.toLong()))
    }

    fun turnPage(direction: Int) {
        if (pager.isScrollInProgress) return
        val target = pager.settledPage + direction
        if (target in 0 until monthCount) scope.launch { pager.animateScrollToPage(target) }
    }

    CalendarScrollSensitivity {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().logPanel(22.dp, 0.dp),
        ) { page ->
            CalendarMonthPage(
                firstMonth.plusMonths(page.toLong()), selected, days, choose, recordedDates,
                previous = { turnPage(-1) }, next = { turnPage(1) },
                hasPrevious = page > 0, hasNext = page < monthCount - 1,
            )
        }
    }
}

@Composable
private fun CalendarMonthPage(
    month: YearMonth, selected: LocalDate, days: Map<LocalDate, Day>, choose: (LocalDate) -> Unit,
    recordedDates: Set<LocalDate>,
    previous: () -> Unit, next: () -> Unit, hasPrevious: Boolean, hasNext: Boolean,
) {
    val startingWeekday = month.atDay(1).dayOfWeek.value - 1
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CalendarMonthArrow(previousMonth = true, enabled = hasPrevious, click = previous)
            Text("${month.year}年${month.monthValue}月", color = LogInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            CalendarMonthArrow(previousMonth = false, enabled = hasNext, click = next)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(11.dp)).background(ColorWhite.copy(alpha = .64f))) {
            "一二三四五六日".forEach {
                Text(it.toString(), Modifier.weight(1f).padding(vertical = 4.dp), color = LogMuted,
                    textAlign = TextAlign.Center, fontSize = 12.sp)
            }
        }
        // Keep the panel height stable while neighboring months share the viewport.
        repeat(6) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { weekday ->
                    val number = week * 7 + weekday - startingWeekday + 1
                    if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(43.dp))
                    else {
                        val date = month.atDay(number)
                        val record = days[date]
                        val active = date == selected
                        val meMood = record?.me?.mood
                        val partnerMood = record?.partner?.mood
                        val recorded = date in recordedDates || meMood != null || partnerMood != null
                        Column(
                            Modifier.weight(1f).heightIn(min = 43.dp).padding(2.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (active) LogPeach else Color.Transparent).press({ choose(date) })
                                .semantics {
                                    contentDescription = logDateText(date) + if (recorded) "，已打卡" else ""
                                    this.selected = active
                                },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            CalendarDateNumber(number, recorded, active)
                            Row(Modifier.height(10.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (meMood != null) Sticker(meMood.stickerId(), Modifier.size(10.dp), "我 ${meMood.title}")
                                if (partnerMood != null) Sticker(partnerMood.stickerId(), Modifier.size(10.dp), "对方 ${partnerMood.title}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CalendarDateNumber(number: Int, recorded: Boolean, active: Boolean) {
    Box(Modifier.heightIn(min = 29.dp), contentAlignment = Alignment.Center) {
        if (recorded) {
            LogIcon(R.drawable.calendar_recorded_heart,
                if (active) Color(0xFFAA4329) else Color(0xFFFFCFC3), Modifier.size(29.dp))
        }
        Text(
            number.toString(), Modifier.offset(y = if (recorded) (-1).dp else 0.dp),
            color = when {
                recorded && active -> ColorWhite
                active -> LogOrange
                else -> LogInk
            },
            fontSize = 13.sp, lineHeight = 18.sp,
            fontWeight = if (active || recorded) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun CalendarMonthArrow(previousMonth: Boolean, enabled: Boolean, click: () -> Unit) {
    Box(Modifier.size(44.dp).press(click, enabled), contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).background(ColorWhite, CircleShape), contentAlignment = Alignment.Center) {
            LogIcon(R.drawable.log_chevron, LogControlInk.copy(alpha = if (enabled) 1f else .3f),
                Modifier.size(16.dp).graphicsLayer { rotationZ = if (previousMonth) 90f else -90f },
                label = if (previousMonth) "上个月" else "下个月")
        }
    }
}

@Composable
fun MoodScreen(
    file: File?, previous: Entry?, back: () -> Unit, download: () -> Unit, playbackError: () -> Unit,
    loadMissing: (suspend (File) -> Unit)? = null, portrait: Boolean = false,
    loadThumbnail: (suspend (File) -> Bitmap?)? = null, save: (Mood, String) -> Unit,
) {
    var mood by rememberSaveable(file?.name) { mutableStateOf((previous?.mood ?: Mood.Calm).name) }
    var note by rememberSaveable(file?.name) { mutableStateOf(previous?.note.orEmpty()) }
    var noteError by remember(file?.name) { mutableStateOf(false) }
    var muted by rememberSaveable(file?.name) { mutableStateOf(false) }
    val time = remember(file?.name) { previous?.time ?: LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) }
    Column(Modifier.fillMaxSize()) {
        SukiPageHeader("编辑心情", back)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val ratio = if (portrait) PortraitVideoFrameRatio else VideoFrameRatio
            val previewFraction = if (maxHeight < 500.dp) .57f else .60f
            val previewHeight = (maxHeight * previewFraction).coerceAtLeast(124.dp)
            val previewWidth = minOf((maxWidth - 24.dp).coerceAtLeast(1.dp), previewHeight * ratio)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.width(previewWidth).aspectRatio(ratio).logPanel(22.dp, 8.dp)) {
                    VideoPreview(file, muted, failed = playbackError, loadMissing = loadMissing,
                        rotatePortrait = !portrait, localPortraitCover = portrait, loadThumbnail = loadThumbnail,
                        showPlayIcon = file != null) {
                        Text(time, Modifier.align(Alignment.TopStart).padding(8.dp)
                            .background(Color.Black.copy(alpha = .42f), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                            color = ColorWhite, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    MoodVideoAction(
                        if (muted) R.drawable.log_volume_off else R.drawable.log_volume_on,
                        if (muted) "开启声音" else "关闭声音",
                        Modifier.align(Alignment.BottomStart).padding(4.dp),
                    ) { muted = !muted }
                    if (file != null) {
                        MoodVideoAction(R.drawable.log_download, "保存原片",
                            Modifier.align(Alignment.BottomEnd).padding(4.dp), download)
                    }
                }
                Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().logPanel(20.dp, 6.dp).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("你现在心情怎么样？", Modifier.padding(start = 2.dp), fontSize = 15.sp,
                        lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = LogInk)
                    Mood.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { value ->
                                MoodTile(value, value.name == mood, Modifier.weight(1f)) { mood = value.name }
                            }
                        }
                    }
                    MoodNoteField(note) {
                        note = it
                        noteError = false
                    }
                    if (noteError) Text("心情备注最多 80 个字", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                CompositionLocalProvider(LocalPeachControls provides true) {
                    Primary("保存编辑", {
                        val text = note.trim()
                        noteError = Character.codePointCount(text, 0, text.length) > 80
                        if (!noteError) save(Mood.valueOf(mood), text)
                    }, Modifier.widthIn(max = 520.dp).fillMaxWidth(), enabled = file != null)
                }
            }
        }
    }
}

@Composable
private fun MoodVideoAction(icon: Int, label: String, modifier: Modifier, click: () -> Unit) {
    Box(modifier.size(44.dp).press(click, showIndication = false), contentAlignment = Alignment.Center) {
        Box(Modifier.size(33.dp).background(ColorWhite.copy(alpha = .91f), CircleShape), contentAlignment = Alignment.Center) {
            LogIcon(icon, LogInk, Modifier.size(20.dp), label)
        }
    }
}

@Composable
private fun MoodNoteField(value: String, change: (String) -> Unit) {
    val updateNote by rememberUpdatedState(change)
    val shape = RoundedCornerShape(12.dp)
    AndroidView(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape)
            .background(PromptFieldFill).border(1.dp, PromptFieldOutline, shape),
        factory = { context ->
            EditText(context).apply {
                val density = resources.displayMetrics.density
                val horizontal = (13 * density).roundToInt()
                val vertical = (8 * density).roundToInt()
                background = null
                setPadding(horizontal, vertical, horizontal, vertical)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                maxLines = 3
                setHorizontallyScrolling(false)
                textSize = 14f
                setTextColor(LogInk.toArgb())
                setHintTextColor(LogMuted.toArgb())
                hint = "写一句今天的心情（选填）"
                setText(value)
                setSelection(text.length)
                doAfterTextChanged { updateNote(it?.toString().orEmpty()) }
            }
        },
        update = { field ->
            // Keep the native editor's selection and IME composition for ordinary typing and deletion.
            if (field.text.toString() != value) {
                val selection = field.selectionStart.takeIf { it >= 0 } ?: value.length
                field.setText(value)
                field.setSelection(selection.coerceAtMost(value.length))
            }
        },
    )
}

@Composable
private fun MoodTile(mood: Mood, selected: Boolean, modifier: Modifier, click: () -> Unit) {
    val scale = animateFloatAsState(if (selected) 1.11f else 1f, spring(dampingRatio = .46f, stiffness = 440f), label = "mood selection")
    val color by animateColorAsState(if (selected) LogPeach else ColorWhite.copy(alpha = .72f), label = "mood tint")
    Row(
        modifier.heightIn(min = 36.dp).clip(CircleShape).background(color)
            .press(click, showIndication = false).semantics { this.selected = selected }.padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Sticker(mood.stickerId(), Modifier.size(19.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value })
        Text(mood.title, color = if (selected) LogOrange else LogInk, fontSize = 12.sp, maxLines = 1)
    }
}

internal data class SettingsBackground(
    val size: IntSize = IntSize.Zero,
    val hasCustomImage: Boolean = false,
    val updating: Boolean = false,
    val error: String? = null,
    val update: (Bitmap?, Long) -> Unit = { _, _ -> },
    val revision: Long = 0L,
    val owner: String? = null,
) {
    val measured: Boolean get() = size.width > 0 && size.height > 0
}

private enum class SettingsBackgroundTarget(val label: String, val icon: SettingsIcon) {
    Home("首页背景", SettingsIcon.Background),
    Unified("统一背景", SettingsIcon.UnifiedBackground),
}

@Composable
internal fun SettingsScreen(
    value: SukiSettings,
    change: (SukiSettings) -> Unit,
    back: () -> Unit,
    homeBackground: SettingsBackground = SettingsBackground(),
    unifiedBackground: SettingsBackground = SettingsBackground(),
    timelineLabel: String = "设置",
    reminderTimelineMode: TimelineMode? = null,
    openTimeline: () -> Unit = {},
    appUpdate: (@Composable () -> Unit)? = null,
    serviceOnline: Boolean? = null,
    backendAddress: String = "",
    recentBackendAddresses: List<String> = emptyList(),
    saveServer: (String) -> Unit = {},
    accountName: String? = null,
    nickname: String? = null,
    logout: () -> Unit = {},
) {
    var showReminderTime by rememberSaveable { mutableStateOf(false) }
    var showConnection by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable(accountName) { mutableStateOf(false) }
    var showBackgroundOptions by rememberSaveable { mutableStateOf(false) }
    var backgroundTarget by rememberSaveable { mutableStateOf<SettingsBackgroundTarget?>(null) }
    var backgroundEditRevision by rememberSaveable { mutableStateOf(0L) }
    var backgroundEditOwner by rememberSaveable { mutableStateOf<String?>(null) }
    val backgrounds = listOf(SettingsBackgroundTarget.Home to homeBackground, SettingsBackgroundTarget.Unified to unifiedBackground)
    val accountLabel = accountName?.let { name ->
        val displayName = nickname?.takeIf { it.isNotBlank() && it != name }
        if (displayName == null) name else "$displayName ($name)"
    }
    val context = LocalContext.current
    var cropSource by rememberSaveable { mutableStateOf<Uri?>(null) }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        cropSource = uri
        if (uri == null) backgroundTarget = null
    }
    var notificationWarning by remember { mutableStateOf(value.pushReminder && !SukiReminderScheduler.notificationsAvailable(context)) }
    var preciseReminders by remember { mutableStateOf(SukiReminderScheduler.preciseSchedulingAvailable(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        preciseReminders = SukiReminderScheduler.preciseSchedulingAvailable(context)
        if (value.pushReminder) notificationWarning = !SukiReminderScheduler.notificationsAvailable(context)
    }
    var nextReminder by remember { mutableLongStateOf(0L) }
    DisposableEffect(context) {
        val unsubscribe = SukiReminderScheduler.observeNextReminder(context) { nextReminder = it }
        onDispose(unsubscribe)
    }
    val notificationsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        notificationWarning = !allowed || !SukiReminderScheduler.notificationsAvailable(context)
        if (!notificationWarning) change(value.copy(pushReminder = true))
    }
    val notificationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        notificationWarning = !SukiReminderScheduler.notificationsAvailable(context)
        if (!notificationWarning && !value.pushReminder) change(value.copy(pushReminder = true))
    }
    val preciseReminderSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        preciseReminders = SukiReminderScheduler.preciseSchedulingAvailable(context)
        SukiReminderScheduler.ensureScheduled(context)
    }
    Column(Modifier.fillMaxSize()) {
        SukiPageHeader("设置", back)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SettingsCard {
                    backgrounds.forEach { (target, background) ->
                        val detail = when {
                            background.updating -> "正在处理…"
                            background.hasCustomImage -> "自定义"
                            else -> "默认"
                        }
                        SettingChoice(target.label, target.icon, detail,
                            enabled = background.measured && !background.updating) {
                            backgroundTarget = target
                            backgroundEditRevision = background.revision
                            backgroundEditOwner = background.owner
                            showBackgroundOptions = true
                        }
                        SettingsDivider()
                    }
                    SettingsRow("状态栏通知提醒", SettingsIcon.Reminder) {
                        SukiSwitch(value.pushReminder, Modifier.semantics { contentDescription = "状态栏通知提醒" }) { enabled ->
                            if (!enabled) {
                                notificationWarning = false
                                change(value.copy(pushReminder = false))
                            } else if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                notificationsPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                notificationWarning = !SukiReminderScheduler.notificationsAvailable(context)
                                if (!notificationWarning) change(value.copy(pushReminder = true))
                            }
                        }
                    }
                    SettingsDivider()
                    val reminderLabel = if (value.remindAtCheckIn) "按打卡时间"
                        else "%02d:%02d".format(value.reminderHour, value.reminderMinute)
                    SettingChoice("每日通知时间", SettingsIcon.Time, reminderLabel) {
                        showReminderTime = true
                    }
                    SettingsDivider()
                    SettingChoice("拍摄时间线", SettingsIcon.Timeline, timelineLabel, click = openTimeline)
                }
                backgrounds.forEach { (_, background) ->
                    background.error?.let {
                        Text(it, Modifier.padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                }
                if (notificationWarning) {
                    TextButton(onClick = { notificationSettings.launch(SukiReminderScheduler.notificationSettings(context)) }) {
                        Text("在手机设置中允许 SukiLog 通知")
                    }
                }
                if (value.pushReminder && !notificationWarning && !preciseReminders) {
                    TextButton(onClick = { preciseReminderSettings.launch(SukiReminderScheduler.preciseSchedulingSettings(context)) }) {
                        Text("允许准点发送状态栏通知")
                    }
                }
            }

            SettingsCard {
                SettingsRow("后端状态", SettingsIcon.Server, Modifier.press({ showConnection = true })) {
                    ServiceStatusBadge(serviceOnline, backendAddress.isNotBlank())
                }
                if (appUpdate != null) {
                    SettingsDivider()
                    appUpdate()
                }
                if (accountLabel != null) {
                    SettingsDivider()
                    SettingChoice("退出登录", SettingsIcon.Logout, accountLabel) { confirmLogout = true }
                }
            }
            if (value.pushReminder && nextReminder > 0L) {
                val planned = Instant.ofEpochMilli(nextReminder).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MM月dd日 HH:mm"))
                val timing = if (preciseReminders) "" else "（可能延迟）"
                Text("下次计划 $planned$timing", Modifier.padding(horizontal = 10.dp), color = SettingsMuted, fontSize = 15.sp)
            }
        }
    }
    backgrounds.firstOrNull { (target, _) -> target == backgroundTarget }?.let { (target, background) ->
        fun saveBackground(crop: Bitmap?) {
            if (background.owner == backgroundEditOwner) background.update(crop, backgroundEditRevision)
            else crop?.recycle()
        }
        fun closeBackgroundOptions() {
            showBackgroundOptions = false
            backgroundTarget = null
        }
        if (showBackgroundOptions) {
            BackgroundOptionsDialog(target.label, background.hasCustomImage, dismiss = ::closeBackgroundOptions,
                choose = {
                    showBackgroundOptions = false
                    backgroundPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                restoreDefault = { closeBackgroundOptions(); saveBackground(null) },
            )
        }
        val source = cropSource
        if (source != null && background.measured) {
            BackgroundCropDialog(source, background.size, {
                cropSource = null
                backgroundTarget = null
            }, save = ::saveBackground)
        }
    }
    if (showReminderTime) {
        ReminderTimePicker(
            hour = value.reminderHour,
            minute = value.reminderMinute,
            remindAtCheckIn = value.remindAtCheckIn,
            timelineMode = reminderTimelineMode,
            dismiss = { showReminderTime = false },
            confirm = { hour, minute, atCheckIn ->
                if (hour == value.reminderHour && minute == value.reminderMinute && atCheckIn == value.remindAtCheckIn) {
                    SukiReminderScheduler.ensureScheduled(context)
                } else {
                    change(value.copy(reminderHour = hour, reminderMinute = minute, remindAtCheckIn = atCheckIn))
                }
                showReminderTime = false
            },
        )
    }
    if (showConnection) {
        MediaConnectionDialog(
            saved = MediaConnection(backendAddress),
            recentAddresses = recentBackendAddresses,
            save = { connection ->
                saveServer(connection.baseUrl)
                showConnection = false
            },
            close = { showConnection = false },
        )
    }
    if (confirmLogout && accountLabel != null) {
        LogoutDialog(accountLabel, dismiss = { confirmLogout = false }, confirm = { confirmLogout = false; logout() })
    }
}

@Composable
internal fun LogoutDialog(accountLabel: String, dismiss: () -> Unit, confirm: () -> Unit) {
    SukiDialog("要暂时离开吗？", dismiss, button = "退出登录", confirm = confirm, cancelLabel = "我再看看") {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Color(0xFFFFF2E8)).padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Sticker(R.drawable.mood_love, Modifier.size(42.dp), "爱心")
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(accountLabel, color = Muted, fontSize = 12.sp)
                Text("退出后要重新登录，\n你们的心情日历会在下次回来时等你。",
                    color = Ink, fontSize = 13.sp, lineHeight = 19.sp)
            }
        }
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
    Box(Modifier.fillMaxSize().sukiPageBackground()) {
        LogScreen(
            days = sample, clipFile = { null }, day = day,
            openCalendar = { calendar = true }, downloadDay = {}, open = {}, more = {},
            calendar = calendar, dismissCalendar = { calendar = false },
            onDate = { day = it; calendar = false }, playbackError = {}, allowPlayback = false,
        )
    }
}

@Preview(name = "心情编辑", widthDp = 360, heightDp = 780)
@Composable
private fun MoodPreview() = SukiTheme {
    Box(Modifier.fillMaxSize().sukiPageBackground()) {
        MoodScreen(file = File("mood-preview.mp4"), previous = null, back = {}, download = {}, playbackError = {},
            portrait = true, save = { _, _ -> })
    }
}

@Preview(name = "设置", widthDp = 360, heightDp = 780)
@Composable
private fun SettingsPreview() = SukiTheme {
    var settings by remember { mutableStateOf(SukiSettings()) }
    Box(Modifier.fillMaxSize().sukiPageBackground()) {
        SettingsScreen(settings, change = { settings = it }, back = {}, appUpdate = {
            SettingChoice("检查更新", SettingsIcon.Update, "0.2.9") {}
        })
    }
}
