package com.suki.diary

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import org.json.JSONObject

private const val SukiLogRefreshIntervalMillis = 15_000L
private class VideoRefreshNotice(val message: String)

private data class UploadSuccess(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

class MainActivity : ComponentActivity() {
    private var openLogRequest by mutableStateOf(false)
    private var showLaunchAnimation by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SukiReminderScheduler.ensureScheduled(this@MainActivity)
                while (isActive) {
                    delay(60_000L - System.currentTimeMillis().mod(60_000L))
                    SukiReminderScheduler.deliverDueToday(this@MainActivity)
                }
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.DKGRAY),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.DKGRAY),
        )
        openLogRequest = intent.getBooleanExtra("openSukiLog", false)
        showLaunchAnimation = savedInstanceState == null && isTaskRoot && !openLogRequest &&
            intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        val diary = ViewModelProvider(this)[DiaryState::class.java]
        val decor = window.decorView
        var firstContentReady = false
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!firstContentReady) return false
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        setContent {
            SukiTheme {
                var anniversarySeed by remember { mutableStateOf<Int?>(null) }
                Box(Modifier.fillMaxSize().background(Paper)) {
                    if (diary.homeBackgroundReady) {
                        Box(if (showLaunchAnimation) Modifier.clearAndSetSemantics { } else Modifier) {
                            SukiApp(
                                diary = diary,
                                openLogRequest = openLogRequest,
                                consumeOpenLogRequest = { openLogRequest = false },
                                celebrateAnniversary = {
                                    if (anniversarySeed == null) anniversarySeed = kotlin.random.Random.nextInt()
                                },
                            )
                        }
                    }
                    anniversarySeed?.let { seed -> AnniversaryFireworks(seed) { anniversarySeed = null } }
                    if (showLaunchAnimation) SukiLaunchAnimation { showLaunchAnimation = false }
                }
                if (diary.homeBackgroundReady || showLaunchAnimation) {
                    SideEffect {
                        if (firstContentReady) return@SideEffect
                        firstContentReady = true
                        decor.postInvalidateOnAnimation()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showLaunchAnimation = false
        openLogRequest = intent.getBooleanExtra("openSukiLog", false)
    }

    override fun onStop() {
        showLaunchAnimation = false
        super.onStop()
    }
}

private enum class Page(
    val requiresLogin: Boolean = true,
    val requiresCouple: Boolean = false,
    val tab: HomeTab? = null,
) {
    Home(requiresLogin = false, tab = HomeTab.Home), Account(false),
    Space(requiresLogin = false, tab = HomeTab.Space), Albums(requiresCouple = true),
    Profile(requiresLogin = false, tab = HomeTab.Profile), Chat, Points,
    Log(requiresCouple = true, tab = HomeTab.Log),
    Camera(requiresCouple = true), Mood(requiresCouple = true),
    Export(requiresCouple = true), Settings(requiresLogin = false), TimelineSettings(requiresCouple = true);

    fun canOpen(signedIn: Boolean, bound: Boolean) = (!requiresLogin || signedIn) && (!requiresCouple || bound)
}

private fun List<String>.homeTab(): HomeTab? = Page.valueOf(last()).tab

@Composable
private fun SukiApp(
    diary: DiaryState,
    cloud: CloudDiary = viewModel(),
    openLogRequest: Boolean = false,
    consumeOpenLogRequest: () -> Unit = {},
    celebrateAnniversary: () -> Unit,
) {
    val timeline = cloud.timeline
    val userId = cloud.profile?.userId ?: 0L
    val logNickname = cloud.profile?.nickname?.takeIf { it.isNotBlank() } ?: Person.Me.title
    fun logDate(now: Instant = timeline.now()): LocalDate {
        timeline.settings?.let { return it.dateAt(now) }
        val zone = cloud.profile?.timeZone?.let(ZoneId::of) ?: ZoneId.systemDefault()
        return now.atZone(zone).toLocalDate()
    }
    val cloudMode = cloud.profile != null
    var path by rememberSaveable { mutableStateOf(arrayListOf(Page.Home.name)) }
    val spaceCacheKey = cloud.albumCacheScope?.id
    val backgroundSync = cloud.sharedBackgrounds
    val backgroundScope = backgroundSync.scope
    val avatarSync = cloud.avatars
    val avatarScope = avatarSync.scope
    val sharedHome = backgroundScope?.backgrounds?.get(SharedBackgroundTarget.Home)
    val sharedSpace = backgroundScope?.backgrounds?.get(SharedBackgroundTarget.Space)
    val homeBackground = if (sharedHome == null) diary.homeBackground else sharedHome.image
    val spaceBackground = if (sharedSpace == null) spaceCacheKey?.let(diary::spaceBackground) else sharedSpace.image
    var dayKey by rememberSaveable { mutableStateOf(logDate().toString()) }
    var followToday by rememberSaveable { mutableStateOf(true) }
    var author by rememberSaveable { mutableStateOf(Person.Me.name) }
    var pendingClip by rememberSaveable { mutableStateOf<String?>(null) }
    var timelineSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    var timelineShowAll by rememberSaveable { mutableStateOf(false) }
    var captureSlot by rememberSaveable { mutableStateOf<Int?>(null) }
    var captureLayout by rememberSaveable { mutableStateOf(2) }
    var captureDate by rememberSaveable { mutableStateOf<String?>(null) }
    var captureRevision by rememberSaveable { mutableStateOf(0L) }
    var captureState by rememberSaveable { mutableStateOf<String?>(null) }
    var editVideoState by rememberSaveable { mutableStateOf<String?>(null) }
    var legacyView by rememberSaveable { mutableStateOf(false) }
    var retake by remember { mutableStateOf<TimelineKey?>(null) }
    var deleteVideo by remember(timeline.scope) { mutableStateOf<TimelineVideoDeletion?>(null) }
    var deletingVideo by remember(timeline.scope) { mutableStateOf(false) }
    var replaceDraft by remember { mutableStateOf<TimelineKey?>(null) }
    var savingDraft by remember { mutableStateOf(false) }
    var timelineSuccess by remember { mutableIntStateOf(0) }
    var timelineUploadError by remember { mutableStateOf<String?>(null) }
    var scheduling by remember { mutableStateOf(false) }
    var calendar by rememberSaveable { mutableStateOf(false) }
    var calendarScrolling by remember { mutableStateOf(false) }
    var cardMenu by rememberSaveable { mutableStateOf(false) }
    var requestedFeature by rememberSaveable { mutableStateOf<String?>(null) }
    var requestedViaTab by rememberSaveable { mutableStateOf(false) }
    var showBinding by rememberSaveable { mutableStateOf(false) }
    var addressLoaded by remember { mutableStateOf(false) }
    val day = LocalDate.parse(dayKey)
    val person = Person.valueOf(author)
    val visibleDays = cloud.days
    val entry = visibleDays[day] ?: Day()
    val current = Page.valueOf(path.last())
    val clock by produceState(timeline.now(), current, timeline.settings) {
        value = timeline.now()
        if (current == Page.Log || current == Page.TimelineSettings || current == Page.Profile) while (isActive) {
            delay(60_000L - timeline.now().toEpochMilli().mod(60_000L))
            value = timeline.now()
        }
    }
    val today = logDate(clock)
    val currentNode = timeline.settings?.keyAt(clock)
    val timelineDay = timeline.days[day]
    var timelineInsertion by remember(timeline.scope, day, current) { mutableStateOf<TimelineInsertion?>(null) }
    var refreshNotice by remember(timeline.scope, day, current) { mutableStateOf<VideoRefreshNotice?>(null) }
    LaunchedEffect(refreshNotice) {
        if (refreshNotice != null) {
            delay(750)
            refreshNotice = null
        }
    }
    val draftTargets = remember(timeline.drafts, timeline.days, timeline.settings) {
        timeline.drafts.keys.associateWith(timeline::displayedDraftKey)
    }
    val recordedDates = remember(timeline.markers, draftTargets) {
        timeline.markers.values.flatten().toSet() + draftTargets.values.map { it.date }
    }
    val manualSlot = timelineSlot?.takeIf { index -> timelineDay?.slots?.any { it.index == index } != false }
    val selectedSlot = if (day == today) {
        currentNode?.takeIf { it.date == day }?.slot
    } else {
        manualSlot ?: timelineDay?.let { value ->
            val recorded = value.records.mapTo(mutableSetOf()) { it.slot }
            draftTargets.values.filter { it.date == day && it.layoutVersion == value.layoutVersion }
                .mapTo(recorded) { it.slot }
            value.slots.firstOrNull { it.index in recorded }?.index ?: value.slots.firstOrNull()?.index
        }
    }
    val pendingNode = draftTargets.entries.firstOrNull { it.value.date == day && it.value.slot == selectedSlot }?.key
        ?: draftTargets.entries.filter { it.value.date == day }.minByOrNull { it.value.slot }?.key
    val pendingConflict = pendingNode != null && pendingNode in timeline.conflicts
    val draftZone = timeline.settings?.zone ?: cloud.profile?.timeZone?.let(ZoneId::of) ?: ZoneId.systemDefault()
    val draftPreviews = remember(draftTargets, timeline.drafts, day, userId, draftZone, timelineDay?.layoutVersion) {
        draftTargets.entries.filter { it.value.date == day && it.value.layoutVersion == timelineDay?.layoutVersion }
            .mapNotNull { (key, display) -> timeline.drafts[key]?.let { display.slot to it.preview(userId, draftZone) } }.toMap()
    }
    val backendAddress = diary.mediaConnection.baseUrl
    var serviceOnline by remember(backendAddress) { mutableStateOf<Boolean?>(null) }
    val serviceAvailable = serviceOnline == true
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val civilToday = clock.atZone(draftZone).toLocalDate()
    val snackbar = remember { SnackbarHostState() }
    val transitionDistance = with(LocalDensity.current) { 16.dp.roundToPx() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(timeline.scope, timeline.settings) {
        SukiReminderScheduler.updateCheckInSchedule(context, timeline.settings)
    }
    val notify: (String) -> Unit = { text -> scope.launch { snackbar.showSnackbar(text, duration = SnackbarDuration.Short) } }
    fun uploaded(text: String) { scope.launch { snackbar.showSnackbar(UploadSuccess(text)) } }
    fun timelinePublished() {
        timelineUploadError = null
        if (path.last() == Page.Log.name) timelineSuccess++
        else uploaded("上传成功，日记已发布")
    }
    LaunchedEffect(timelineSuccess) {
        if (timelineSuccess > 0) {
            delay(2800)
            timelineSuccess = 0
        }
    }
    LaunchedEffect(timelineUploadError) {
        if (timelineUploadError != null) {
            delay(3800)
            timelineUploadError = null
        }
    }
    fun pathTo(origin: ArrayList<String>, page: Page) =
        if (origin.last() == page.name) origin else ArrayList(origin + page.name)

    fun push(page: Page) { path = pathTo(path, page) }
    fun pop() { if (path.size > 1) path = ArrayList(path.dropLast(1)) }
    fun accountOrigin() = if (path.size > 1 && path.last() == Page.Account.name) ArrayList(path.dropLast(1))
        else arrayListOf(Page.Home.name)

    fun openLogDate(date: LocalDate) {
        dayKey = date.toString()
        followToday = date == logDate()
        timelineSlot = null
        timelineShowAll = false
        legacyView = false
    }
    LaunchedEffect(today, current, followToday) {
        if (current == Page.Log && followToday && dayKey != today.toString()) openLogDate(today)
    }
    fun startTimelineCamera(key: TimelineKey) {
        if (timeline.settings?.keyAt(timeline.now()) != key) {
            openLogDate(logDate())
            notify("已切换到当前可拍摄的时间点")
            return
        }
        captureDate = key.date.toString()
        captureSlot = key.slot
        captureLayout = key.layoutVersion
        captureRevision = timeline.mine(key, userId)?.revision ?: 0L
        captureState = null
        editVideoState = null
        author = Person.Me.name
        timelineSlot = key.slot
        timelineShowAll = false
        push(Page.Camera)
    }
    fun clipFile(name: String): File? = cloud.file(name)
    fun discardPending() {
        pendingClip?.let { clipFile(it)?.delete() }
        pendingClip = null
        captureState = null
        editVideoState = null
    }
    fun clearRequestedFeature() {
        requestedFeature = null
        requestedViaTab = false
    }
    fun openFeature(page: Page, origin: ArrayList<String> = path, viaTab: Boolean = false) {
        if (page.requiresLogin && cloud.profile == null) {
            requestedFeature = page.name
            requestedViaTab = viaTab
            showBinding = false
            path = pathTo(origin, Page.Account)
            return
        }
        if (page.requiresCouple && !cloud.bound) {
            requestedFeature = page.name
            requestedViaTab = viaTab
            path = origin
            showBinding = true
            return
        }
        clearRequestedFeature()
        showBinding = false
        if (viaTab) {
            calendar = false
            cardMenu = false
        }
        val destinationOrigin = if (viaTab) arrayListOf(Page.Home.name) else origin
        path = when (page) {
            Page.Log, Page.Camera -> {
                openLogDate(logDate())
                pathTo(destinationOrigin, Page.Log)
            }
            else -> pathTo(destinationOrigin, page)
        }
    }
    fun finishLogin() {
        if (path.last() != Page.Account.name) return
        val requested = requestedFeature?.let(Page::valueOf) ?: Page.Home
        val origin = if (requested == Page.Home) arrayListOf(Page.Home.name) else accountOrigin()
        openFeature(requested, origin, viaTab = requestedViaTab)
    }

    fun saveServer(address: String) {
        diary.updateMediaConnection(MediaConnection(address))
        cloud.select(address)
    }
    fun back() {
        when {
            savingDraft -> Unit
            current == Page.Space -> pop()
            calendar -> calendar = false
            cardMenu -> cardMenu = false
            current == Page.Log && legacyView -> legacyView = false
            current == Page.Account -> { clearRequestedFeature(); pop() }
            current == Page.Mood -> { discardPending(); pop() }
            else -> pop()
        }
    }

    var pendingGalleryWrite by remember { mutableStateOf<GalleryWrite?>(null) }
    var syncing by remember { mutableStateOf(false) }
    val loadMissing: (suspend (File) -> Unit)? = if (cloudMode && cloud.bound && serviceAvailable) {
        { file -> cloud.getClip(file.name); Unit }
    } else null
    val loadVideoThumbnail: (suspend (File) -> Bitmap?)? = if (cloudMode && cloud.bound && serviceAvailable) {
        { file -> cloud.timelineCover(file, allowRemote = true) }
    } else null

    suspend fun runNetwork(showError: Boolean, action: suspend () -> Unit) {
        try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (showError || error is MediaRequestException && error.code == "REFRESH_INVALID") {
                notify((error as? MediaRequestException)?.message ?: "操作失败，网络恢复后可重试")
            }
        }
    }

    fun launchNetwork(showError: Boolean = true, action: suspend () -> Unit) {
        scope.launch { runNetwork(showError, action) }
    }

    fun refreshCheckInsNow() {
        launchNetwork(showError = false) { timeline.refreshCheckIns() }
    }

    suspend fun syncPending() {
        val count = cloud.syncDrafts()
        if (count > 0) {
            refreshCheckInsNow()
            if (path.last() == Page.Log.name) timelinePublished()
            else uploaded(if (count == 1) "记录已同步" else "${count} 条记录已同步")
        }
    }

    fun saveSharedBackground(
        owner: SharedBackgrounds.Scope, target: SharedBackgroundTarget, revision: Long, crop: Bitmap?,
    ) {
        scope.launch {
            try {
                if (backgroundSync.update(owner, target, revision, crop)) notify("共享背景已保存")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (backgroundSync.scope === owner) {
                    notify(when {
                        error is MediaRequestException && error.status in setOf(404, 405) -> "请更新后端后再同步背景"
                        error is MediaRequestException -> error.message ?: "背景保存失败，请重试"
                        else -> "背景保存失败，请检查网络后重试"
                    })
                }
            }
        }
    }

    fun saveProfileAvatar(owner: UserAvatars.Scope, crop: Bitmap) {
        scope.launch {
            try {
                if (avatarSync.update(owner, crop)) notify("头像已更新")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (avatarSync.scope === owner) {
                    notify(when {
                        error is MediaRequestException && error.status in setOf(404, 405) -> "请更新后端后再更换头像"
                        error is MediaRequestException -> error.message ?: "头像保存失败，请重试"
                        else -> "头像保存失败，请重试"
                    })
                }
            }
        }
    }
    suspend fun reportUpload(showElsewhere: Boolean, action: suspend () -> Boolean) {
        try {
            if (action()) {
                timelinePublished()
                refreshCheckInsNow()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val message = (error as? MediaRequestException)?.message ?: "上传失败，草稿已保存在本机"
            if (path.last() == Page.Log.name) {
                timelineSuccess = 0
                timelineUploadError = message
            } else if (showElsewhere || error is MediaRequestException && error.code == "REFRESH_INVALID") notify(message)
        }
    }

    suspend fun syncTimelinePending() {
        val owner = timeline.scope ?: return
        for (key in timeline.drafts.keys.toList()) {
            if (owner != timeline.scope) break
            reportUpload(showElsewhere = false) { timeline.drafts[key] != null && timeline.sync(key, userId) }
        }
    }

    LaunchedEffect(diary.mediaConnection.baseUrl) {
        cloud.select(diary.mediaConnection.baseUrl)
        addressLoaded = true
    }
    LaunchedEffect(spaceCacheKey) {
        if (spaceCacheKey != null) diary.loadSpaceBackground(spaceCacheKey)
    }
    LaunchedEffect(backgroundScope) {
        backgroundScope?.let { backgroundSync.load(it) }
    }
    val visibleBackground = when (current) {
        Page.Home -> SharedBackgroundTarget.Home
        Page.Space -> SharedBackgroundTarget.Space
        else -> null
    }
    LaunchedEffect(backgroundScope, visibleBackground, serviceAvailable, lifecycle) {
        if (backgroundScope == null || !serviceAvailable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            runNetwork(showError = false) { backgroundSync.refresh(backgroundScope, visibleBackground) }
            if (visibleBackground != null) {
                while (isActive) {
                    delay(20_000)
                    runNetwork(showError = false) { backgroundSync.refresh(backgroundScope, visibleBackground) }
                }
            }
        }
    }
    val avatarPage = current.takeIf { it == Page.Profile || it == Page.Log || it == Page.Space }
    LaunchedEffect(avatarScope, avatarPage, serviceAvailable, lifecycle) {
        if (avatarScope == null || avatarPage == null) return@LaunchedEffect
        val profileAvatar = avatarPage == Page.Profile
        avatarSync.load(avatarScope, profileAvatar)
        if (!serviceAvailable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                runNetwork(showError = false) { avatarSync.refresh(avatarScope, profileAvatar) }
                delay(20_000)
            }
        }
    }
    val legacyPendingToday = cloud.isPending(civilToday)
    var unboundPoints by remember(backendAddress, userId) { mutableStateOf<Long?>(null) }
    val checkInPoints = if (cloud.bound) timeline.checkIns?.points else unboundPoints
    suspend fun refreshProfileData() {
        if (timeline.scope != null) timeline.refreshCheckIns()
        else unboundPoints = cloud.loadPoints().balance
    }
    LaunchedEffect(current, userId, timeline.scope, serviceAvailable, civilToday, lifecycle) {
        if (current != Page.Profile || userId == 0L || !serviceAvailable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                runNetwork(showError = false) { refreshProfileData() }
                delay(120_000L)
            }
        }
    }
    LaunchedEffect(openLogRequest, addressLoaded) {
        if (openLogRequest && addressLoaded) {
            openFeature(Page.Log)
            consumeOpenLogRequest()
        }
    }
    LaunchedEffect(backendAddress, lifecycle) {
        if (backendAddress.isBlank()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            serviceOnline = null
            while (isActive) {
                serviceOnline = MediaApi.serviceIsOnline(backendAddress)
                delay(15_000)
            }
        }
    }
    LaunchedEffect(addressLoaded, backendAddress, serviceAvailable, cloud.requiresLogin, lifecycle) {
        if (!addressLoaded || !serviceAvailable || cloud.requiresLogin) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val waitMillis = try {
                    cloud.keepSessionFresh() ?: 60_000L
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    30_000L
                }
                delay(waitMillis.coerceAtLeast(1_000L))
            }
        }
    }
    LaunchedEffect(current, cloudMode, cloud.bound, addressLoaded, showBinding, requestedFeature, requestedViaTab) {
        if (!addressLoaded) return@LaunchedEffect
        val requested = requestedFeature?.let(Page::valueOf)
        when {
            !current.canOpen(cloudMode, cloud.bound) -> {
                calendar = false
                cardMenu = false
                openFeature(
                    if (current in setOf(Page.Mood, Page.Camera, Page.Export, Page.Settings, Page.TimelineSettings)) Page.Log else current,
                    arrayListOf(Page.Home.name),
                )
            }
            showBinding && !cloudMode -> {
                showBinding = false
                push(Page.Account)
            }
            showBinding && cloud.bound -> {
                openFeature(requested ?: Page.Space, if (current == Page.Account) accountOrigin() else path,
                    viaTab = requestedViaTab)
            }
        }
    }
    LaunchedEffect(backendAddress, serviceAvailable, userId, cloud.bound, lifecycle) {
        if (!serviceAvailable || userId == 0L) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            runNetwork(showError = false) { cloud.refreshProfile() }
            if (cloud.bound) {
                runNetwork(showError = false) { syncPending() }
                runNetwork(showError = false) { syncTimelinePending() }
            }
        }
    }
    val viewingDiary = current == Page.Log || current == Page.Chat
    val viewingTimelineSettings = current == Page.Log || current == Page.TimelineSettings
    var logCacheReady by remember(timeline.scope, day) { mutableStateOf(false) }
    var logLoadFailed by remember(timeline.scope, day) { mutableStateOf(false) }
    var settingsLoadFailed by remember(timeline.scope) { mutableStateOf(false) }
    val checkingBackend = backendAddress.isNotBlank() && serviceOnline == null

    LaunchedEffect(viewingDiary, day, timeline.scope, serviceAvailable, lifecycle) {
        if (!viewingDiary || !cloud.bound || !serviceAvailable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(180)
            while (isActive) {
                if (!calendarScrolling) {
                    runNetwork(showError = false) { cloud.refreshDayIfStale(day) }
                    runNetwork(showError = false) { cloud.refreshMonth(YearMonth.from(day)) }
                }
                delay(SukiLogRefreshIntervalMillis)
            }
        }
    }
    LaunchedEffect(current) { if (current != Page.Chat) calendarScrolling = false }

    LaunchedEffect(viewingTimelineSettings, timeline.scope, serviceAvailable, lifecycle) {
        if (!serviceAvailable || timeline.scope == null || !viewingTimelineSettings) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(180)
            while (isActive) {
                runNetwork(showError = false) {
                    try {
                        timeline.refreshSettings(ifStale = true)
                        settingsLoadFailed = false
                    } catch (error: Exception) {
                        if (error !is CancellationException) settingsLoadFailed = true
                        throw error
                    }
                }
                delay(SukiLogRefreshIntervalMillis)
            }
        }
    }
    LaunchedEffect(current == Page.Log, day, timeline.scope) {
        if (current == Page.Log && timeline.scope != null) timeline.loadCachedDay(day)
        if (current == Page.Log) logCacheReady = true
    }
    LaunchedEffect(current == Page.Log, day, timeline.scope, serviceAvailable, lifecycle) {
        if (!serviceAvailable || timeline.scope == null || current != Page.Log) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            delay(180)
            while (isActive) {
                runNetwork(showError = false) {
                    try {
                        timeline.refreshDayIfStale(day)
                        logLoadFailed = false
                    } catch (error: Exception) {
                        if (error !is CancellationException) logLoadFailed = true
                        throw error
                    }
                }
                runNetwork(showError = false) { timeline.refreshMonth(YearMonth.from(day)) }
                delay(SukiLogRefreshIntervalMillis)
            }
        }
    }

    fun cleanGalleryRequest(request: GalleryWrite?) {
        if (request is GalleryWrite.Clip && request.temporary) request.file.delete()
    }
    fun runGalleryWrite(request: GalleryWrite) {
        scope.launch {
            val uri = try { writeToGallery(context, request) } finally { cleanGalleryRequest(request) }
            if (uri == null) notify("保存失败，请重试") else notify("已保存到相册")
        }
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val request = pendingGalleryWrite
        pendingGalleryWrite = null
        if (allowed && request != null) runGalleryWrite(request) else {
            cleanGalleryRequest(request)
            notify("请授权后再保存到相册")
        }
    }
    fun saveToGallery(request: GalleryWrite) {
        if (Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingGalleryWrite = request
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else runGalleryWrite(request)
    }

    fun sync(date: LocalDate) {
        if (!cloud.bound || syncing) return
        syncing = true
        launchNetwork {
            try {
                reportUpload(showElsewhere = true) { cloud.syncDraft(date) }
            } finally {
                syncing = false
            }
        }
    }

    fun syncNode(key: TimelineKey, replaceRevision: Long? = null) {
        if (!cloud.bound) return
        val owner = timeline.scope
        launchNetwork {
            reportUpload(showElsewhere = true) { owner == timeline.scope && timeline.sync(key, userId, replaceRevision) }
        }
    }

    suspend fun localOrDownload(name: String): File {
        val local = clipFile(name)
        if (local?.isFile == true) return local
        if (cloudMode && cloud.bound) return cloud.getClip(name)
        throw IOException("视频不在本机")
    }

    fun saveClip(name: String) = launchNetwork { saveToGallery(GalleryWrite.Clip(localOrDownload(name))) }

    suspend fun dailyVideoClips(date: LocalDate, owner: String): DailyVideoClips {
        timeline.loadCachedDay(date)
        val fromCache = serviceOnline == false
        if (!fromCache) {
            timeline.refreshDay(date)
            if (timeline.scope != owner) throw CancellationException("记录所属账号已切换")
            cloud.refreshDay(date)
        }
        if (timeline.scope != owner) throw CancellationException("记录所属账号已切换")
        val legacy = cloud.days[date]
        val videos = timeline.videoEntriesForExport(date, userId) + listOfNotNull(legacy?.me, legacy?.partner)
        val orderedClips = videos.filter { it.clip.isNotBlank() }
            .distinctBy { it.clip }
            .sortedWith(compareBy<Entry> { video ->
                video.recordedAt ?: date.atTime(LocalTime.parse(video.time)).atZone(draftZone).toInstant()
            }.thenBy { it.clip })
            .map { it.clip }
        return DailyVideoClips(orderedClips, fromCache)
    }

    suspend fun refreshLogVideos(): Boolean {
        val owner = timeline.scope ?: return false
        return try {
            val legacy = legacyView
            val previousLegacy = cloud.days[day]?.partner?.clip
            val previousVideos = timeline.days[day]?.records.orEmpty().associate { (it.slot to it.userId) to it.media.clip }
            if (legacy) cloud.refreshDay(day) else timeline.refreshDay(day)
            if (timeline.scope != owner || path.last() != Page.Log.name || dayKey != day.toString() || legacyView != legacy) {
                return false
            }
            val partnerUpdated = if (legacy) {
                val partner = cloud.days[day]?.partner
                partner != null && partner.clip != previousLegacy
            } else {
                val fresh = timeline.days[day]
                val changed = fresh?.records.orEmpty().filter { it.media.clip != previousVideos[it.slot to it.userId] }
                val partnerSlots = changed.filter { it.userId != userId }.mapTo(mutableSetOf()) { it.slot }
                val byTime = fresh?.slots.orEmpty().asReversed().map { it.index }
                val partnerFirst = byTime.filter { it in partnerSlots }
                val changedSlots = changed.mapTo(mutableSetOf()) { it.slot }
                val mine = byTime.filter { it in changedSlots && it !in partnerSlots }
                if (changed.isNotEmpty()) {
                    timelineInsertion = TimelineInsertion((partnerFirst + mine + timelineInsertion?.slots.orEmpty()).distinct())
                    if (!timelineShowAll && day != today) {
                        timelineSlot = partnerFirst.firstOrNull() ?: mine.firstOrNull() ?: timelineSlot
                    }
                }
                logLoadFailed = false
                partnerFirst.isNotEmpty()
            }
            refreshNotice = VideoRefreshNotice(if (partnerUpdated) "对方有新视频" else "视频已刷新")
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (timeline.scope == owner && path.last() == Page.Log.name && dayKey == day.toString()) {
                notify((error as? MediaRequestException)?.message ?: "刷新失败，请重试")
            }
            false
        }
    }

    suspend fun refreshProfileCheckIns(): Boolean {
        if (userId == 0L) return false
        return try {
            refreshProfileData()
            cloud.profile?.userId == userId && path.last() == Page.Profile.name
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (cloud.profile?.userId == userId && path.last() == Page.Profile.name) {
                notify((error as? MediaRequestException)?.message ?: "打卡统计刷新失败，请重试")
            }
            false
        }
    }

    val selectedTab = path.homeTab()
    val tabState = key(backendAddress, userId, cloud.profile?.coupleId) { rememberSaveableStateHolder() }
    var lastTabPress by remember { mutableLongStateOf(0L) }
    var deferredTab by remember { mutableStateOf<Page?>(null) }
    LaunchedEffect(deferredTab) {
        if (deferredTab != null) {
            delay(140)
            deferredTab = null
        }
    }
    val layoutDirection = LocalLayoutDirection.current
    var unifiedBackgroundSize by remember { mutableStateOf(IntSize.Zero) }
    val homeBackgroundLoading = !addressLoaded || backgroundScope?.loaded == false
    val spaceBackgroundLoading = backgroundScope?.loaded == false ||
        (sharedSpace == null && spaceCacheKey != null && !diary.isSpaceBackgroundReady(spaceCacheKey))
    val homeBackgroundTransition = rememberBackgroundTransition(backgroundScope, homeBackground, !homeBackgroundLoading)
    val spaceBackgroundTransition = rememberBackgroundTransition(backgroundScope, spaceBackground, !spaceBackgroundLoading)
    val pageBackground = when (current) {
        Page.Space, Page.Albums, Page.Chat, Page.Profile, Page.Points, Page.Settings, Page.Log, Page.Export, Page.Mood ->
            Modifier.sukiPageBackground(diary.unifiedBackground)
        Page.Account -> Modifier.accountBackground()
        Page.Camera -> Modifier.logBackground()
        else -> null
    }
    BackHandler(path.size > 1 || calendar || cardMenu, onBack = ::back)
    HomeNavigationLayout(
        selectedTab = selectedTab,
        onSelect = { tab ->
            val page = Page.entries.first { it.tab == tab }
            if (path.last() != page.name) {
                val now = SystemClock.elapsedRealtime()
                val rapid = lastTabPress != 0L && now - lastTabPress < 260L
                lastTabPress = now
                openFeature(page, viaTab = true)
                deferredTab = page.takeIf { rapid && it == Page.Log && path.last() == it.name }
            }
        },
        modifier = Modifier.fillMaxSize()
            .onSizeChanged { unifiedBackgroundSize = it }
            .then(pageBackground ?: Modifier.background(Paper))
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        containerColor = if (pageBackground != null) Color.Transparent else Paper,
    ) { homeBackgroundSize ->
        AnimatedContent(
            targetState = path,
            transitionSpec = {
                val stackDirection = if (targetState.size >= initialState.size) 1 else -1
                val fromTab = initialState.homeTab()
                val toTab = targetState.homeTab()
                val transition = if (fromTab != null && toTab != null) {
                    val tabDirection = toTab.ordinal.compareTo(fromTab.ordinal).takeIf { it != 0 } ?: stackDirection
                    val direction = if (layoutDirection == LayoutDirection.Ltr) tabDirection else -tabDirection
                    homeTabTransition(direction, transitionDistance)
                } else {
                    stackPageTransition(stackDirection)
                }
                transition.using(null)
            },
            contentKey = { it.last() },
            label = "screen navigation",
            modifier = Modifier.fillMaxSize().clipToBounds(),
        ) { pagePath ->
            val page = Page.valueOf(pagePath.last())
            if (!page.canOpen(cloudMode, cloud.bound) ||
                (page.tab != null && current.tab != null && page != current)
            ) return@AnimatedContent
            if (page == deferredTab) {
                LoadingPlaceholder(Modifier.padding(16.dp))
                return@AnimatedContent
            }
            when (page) {
                Page.Home -> HomeScreen(
                    onSettings = { openFeature(Page.Settings) },
                    background = homeBackgroundTransition,
                    backgroundLoading = homeBackgroundLoading,
                    visible = current == Page.Home,
                )
                Page.Account -> AccountScreen(
                    cloud.profile, ::back,
                    { username, password, rememberLogin ->
                        if (cloud.login(username, password, rememberLogin)) finishLogin()
                    },
                    cloud::register, { openFeature(Page.Space) }, backendAddress,
                    loadSavedLogins = cloud::savedLogins,
                    initialUsername = cloud.loginUsername, loginMessage = cloud.loginRequiredMessage,
                )
                Page.Space -> SpaceScreen(
                    album = { openFeature(Page.Albums) },
                    celebrateAnniversary = celebrateAnniversary,
                    background = spaceBackground,
                    backgroundLoading = spaceBackgroundLoading,
                    backgroundTransition = spaceBackgroundTransition,
                    visible = current == Page.Space,
                    backgroundUpdating = backgroundScope?.writing == SharedBackgroundTarget.Space,
                    backgroundRevision = sharedSpace?.revision ?: 0L,
                    backgroundOwner = backgroundScope,
                    paired = cloud.bound,
                    myAvatar = avatarScope?.myThumbnail,
                    partnerAvatar = avatarScope?.partnerThumbnail,
                    connectLabel = if (cloudMode && !cloud.bound) "绑定情侣" else null,
                    connect = {
                        requestedFeature = Page.Space.name
                        requestedViaTab = false
                        showBinding = true
                    },
                    changeBackground = if (backgroundScope == null) null else { crop, revision ->
                        saveSharedBackground(backgroundScope, SharedBackgroundTarget.Space, revision, crop)
                    },
                )
                Page.Albums -> cloud.albumCacheScope?.let { albumScope ->
                    key(albumScope.id) { AlbumScreen(cloud, ::back, ::uploaded, serviceAvailable, checkingBackend) }
                }
                Page.Profile -> ProfileScreen(
                    nickname = cloud.profile?.nickname ?: "我的昵称",
                    stats = timeline.checkIns,
                    points = checkInPoints,
                    refreshCheckIns = if (userId != 0L && current == Page.Profile) ::refreshProfileCheckIns else null,
                    mineToday = when {
                        !cloud.bound -> false
                        legacyPendingToday || timeline.drafts.values.any {
                            it.capture.time.atZone(draftZone).toLocalDate() == civilToday
                        } -> true
                        else -> timeline.checkIns?.takeIf { it.date == civilToday }?.mineToday
                    },
                    partnerToday = if (!cloud.bound) false else timeline.checkIns?.takeIf { it.date == civilToday }?.partnerToday,
                    onSettings = { openFeature(Page.Settings) },
                    onCalendar = { openFeature(Page.Chat) },
                    onPoints = { openFeature(Page.Points) },
                    avatar = avatarScope?.profileImage,
                    avatarOwner = avatarScope?.id,
                    avatarUploading = avatarScope?.uploading == true,
                    saveAvatar = avatarScope?.let { owner -> { crop -> saveProfileAvatar(owner, crop) } },
                    saveAvatarImage = { saveToGallery(GalleryWrite.Photo(it)) },
                    signInForAvatar = {
                        requestedFeature = Page.Profile.name
                        requestedViaTab = false
                        showBinding = false
                        push(Page.Account)
                    },
                )
                Page.Points -> key(backendAddress, userId) {
                    ProfilePointsScreen(checkInPoints, draftZone, ::back, cloud::loadPoints)
                }
                Page.Chat -> tabState.SaveableStateProvider(Page.Chat.name) {
                    ChatScreen(
                        profile = cloud.profile,
                        back = ::back,
                        networkAvailable = serviceAvailable,
                        days = cloud.calendarDays,
                        selectedDate = day,
                        onDate = { date ->
                            if (date == day && cloud.bound && serviceAvailable) launchNetwork(showError = false) { cloud.refreshDay(date) }
                            dayKey = date.toString()
                        },
                        onMonth = { month ->
                            if (cloud.bound && serviceAvailable) {
                                launchNetwork(showError = false) { cloud.refreshMonth(month) }
                                launchNetwork(showError = false) { timeline.refreshMonth(month) }
                            }
                        },
                        onScrollState = { calendarScrolling = it },
                        recordedDates = recordedDates,
                        openDiary = {
                            openFeature(Page.Log)
                            if (path.last() == Page.Log.name) openLogDate(day)
                        },
                    )
                }
                Page.Log -> LogScreen(
                    visibleDays, ::clipFile, day, { calendar = true },
                    downloadDay = { if (path.last() == Page.Log.name && timeline.scope != null) push(Page.Export) },
                    open = {},
                    more = { author = it.name; cardMenu = true },
                    calendar = calendar,
                    dismissCalendar = { calendar = false },
                    onDate = { date ->
                        openLogDate(date)
                        calendar = false
                        if (date == day && cloud.bound && serviceAvailable) launchNetwork(showError = false) { timeline.refreshDay(date) }
                    },
                    playbackError = { notify("这段视频暂时无法播放") },
                    allowPlayback = current == Page.Log && !cardMenu,
                    calendarDays = cloud.calendarDays,
                    onMonth = { month ->
                        if (cloud.bound && serviceAvailable) {
                            launchNetwork(showError = false) { cloud.refreshMonth(month) }
                            launchNetwork(showError = false) { timeline.refreshMonth(month) }
                        }
                    },
                    recordDate = LocalDate.MIN,
                    allowPartnerRecording = false,
                    transfer = timeline.transfer ?: cloud.transfer,
                    uploadSuccess = timelineSuccess > 0,
                    uploadError = timelineUploadError,
                    retryPending = when {
                        legacyView && cloud.isPending(day) && !syncing -> ({ sync(day) })
                        !legacyView && pendingNode != null -> ({
                            if (pendingConflict) launchNetwork {
                                timeline.refreshDraftTarget(pendingNode)
                                replaceDraft = pendingNode
                            } else syncNode(pendingNode)
                        })
                        else -> null
                    },
                    pendingMessage = when {
                        legacyView -> "记录已存到本机，等待同步"
                        pendingConflict -> "该节点已有更新，草稿仍保存在本机"
                        else -> "视频已存到本机，等待同步"
                    },
                    retryLabel = if (!legacyView && pendingConflict) "处理冲突" else "立即同步",
                    loadMissing = loadMissing,
                    loadThumbnail = loadVideoThumbnail,
                    recordedDates = recordedDates,
                    refreshVideos = if (timeline.scope != null) ::refreshLogVideos else null,
                    myName = logNickname,
                    avatarForPerson = { person ->
                        if (person == Person.Me) avatarScope?.myThumbnail else avatarScope?.partnerThumbnail
                    },
                    timelineContent = if (legacyView) null else { playbackAllowed ->
                        key(timeline.scope, day) {
                            TimelineBrowser(
                                day, timelineDay, currentNode, selectedSlot, timelineInsertion, userId,
                                draftPreviews,
                                listOfNotNull(entry.me, entry.partner).size,
                                playbackAllowed && current == Page.Log && retake == null && replaceDraft == null &&
                                    deleteVideo == null && !deletingVideo,
                                myName = logNickname,
                                avatarForRecord = { person, authorId ->
                                    when {
                                        authorId != null -> avatarScope?.thumbnail(authorId)
                                        person == Person.Me -> avatarScope?.myThumbnail
                                        else -> avatarScope?.partnerThumbnail
                                    }
                                },
                                all = timelineShowAll,
                                switchView = { all -> timelineShowAll = all },
                                capture = { key ->
                                    if (timeline.mine(key, userId) != null || key.slot in draftPreviews) retake = key
                                    else startTimelineCamera(key)
                                },
                                edit = { target ->
                                    editVideoState = target.json().put("scope", timeline.scope).toString()
                                    push(Page.Mood)
                                },
                                delete = { deleteVideo = it },
                                showLegacy = { legacyView = true },
                                file = ::clipFile, cachedCover = cloud::cachedTimelineCover,
                                loadCover = cloud::timelineCover, loadVideo = cloud::timelineVideo,
                                downloadVideo = { cloud.getClip(it.name) },
                                networkAvailable = serviceAvailable,
                                loading = !logCacheReady || checkingBackend || (serviceAvailable && !logLoadFailed),
                                failed = { notify("这段视频暂时无法播放") },
                                retry = { launchNetwork { timeline.refreshSettings(); timeline.refreshDay(day) } },
                            )
                        }
                    },
                )
                Page.Camera -> CaptureScreen({
                    val date = captureDate?.let(LocalDate::parse) ?: throw IOException("请选择拍摄节点")
                    val slot = captureSlot ?: throw IOException("请选择拍摄节点")
                    val target = timeline.capture(TimelineKey(date, slot, captureLayout), userId, captureRevision)
                    cloud.newClip().also { captureState = target.json().toString() }
                }, ::back) { file ->
                    if (path.last() == Page.Camera.name && cloud.bound) {
                        pendingClip?.let { clipFile(it)?.delete() }
                        pendingClip = file.name
                        path = ArrayList(path.dropLast(1) + Page.Mood.name)
                    } else file.delete()
                }
                Page.Mood -> {
                    val staged = pendingClip
                    val target = captureState?.let { TimelineCapture.read(JSONObject(it)) }
                    val editState = editVideoState?.let(::JSONObject)
                    val editTarget = editState?.let { TimelineVideoTarget.read(it) }
                    val sameEditOwner = editState != null && editState.optString("scope") == timeline.scope
                    LaunchedEffect(editTarget, sameEditOwner, serviceAvailable) {
                        if (editTarget != null && sameEditOwner && timeline.video(editTarget, userId) == null) {
                            timeline.loadCachedDay(editTarget.key.date)
                            if (serviceAvailable) runNetwork(showError = false) { timeline.refreshDay(editTarget.key.date) }
                        }
                    }
                    val existing = when {
                        editTarget != null -> if (sameEditOwner) timeline.video(editTarget, userId) else null
                        target != null -> timeline.mine(target.key, userId)?.media
                        else -> entry.entry(person)
                    }
                    val file = (staged ?: existing?.clip)?.let(::clipFile)
                    MoodScreen(
                        file, existing, ::back,
                        download = { file?.let { saveClip(it.name) } },
                        playbackError = { notify("这段视频暂时无法播放") },
                        loadMissing = loadMissing,
                        portrait = target != null || editTarget != null,
                        loadThumbnail = loadVideoThumbnail.takeIf { staged == null },
                    ) { mood, note ->
                        if (!savingDraft) launchNetwork {
                            savingDraft = true
                            try {
                                val saved = when {
                                    !cloud.bound -> false
                                    editTarget != null -> sameEditOwner && timeline.editVideo(editTarget, userId, mood, note)
                                    target == null -> cloud.saveDraft(day, mood, note, staged)
                                    staged != null -> timeline.save(target, mood, note, staged)
                                    else -> false
                                }
                                if (saved && current == Page.Mood) {
                                    pendingClip = null
                                    captureState = null
                                    editVideoState = null
                                    if (target != null) {
                                        dayKey = target.key.date.toString()
                                        followToday = target.key.date == logDate()
                                        timelineSlot = target.key.slot
                                        timelineShowAll = false
                                    }
                                    pop()
                                    when {
                                        editTarget != null -> notify("心情已保存")
                                        target != null -> syncNode(target.key)
                                        else -> sync(day)
                                    }
                                } else if (!saved) notify("记录保存失败")
                            } finally {
                                savingDraft = false
                            }
                        }
                    }
                }
                Page.Export -> {
                    val owner = timeline.scope
                    key(owner) {
                        VideoDownloadScreen(
                            date = day,
                            active = current == Page.Export && owner != null,
                            back = ::back,
                            loadClips = { dailyVideoClips(day, checkNotNull(owner)) },
                            prepareClip = { name ->
                                if (owner != timeline.scope) throw CancellationException("记录所属账号已切换")
                                val local = clipFile(name)
                                val exists = withContext(Dispatchers.IO) { local?.isFile == true && local.length() >= 16 }
                                if (owner != timeline.scope) throw CancellationException("记录所属账号已切换")
                                val file = if (exists) checkNotNull(local) else cloud.getClip(name)
                                if (owner != timeline.scope) throw CancellationException("记录所属账号已切换")
                                file
                            },
                            notify = notify,
                        )
                    }
                }
                Page.Settings -> SettingsScreen(
                    diary.settings, diary::updateSettings, ::back,
                    homeBackground = SettingsBackground(
                        size = homeBackgroundSize,
                        hasCustomImage = homeBackground != null,
                        updating = if (backgroundScope == null) diary.homeBackgroundUpdating
                            else !backgroundScope.loaded || backgroundScope.writing != null,
                        error = diary.homeBackgroundError.takeIf { backgroundScope == null },
                        update = { crop, revision ->
                            if (backgroundScope == null) diary.updateHomeBackground(crop)
                            else saveSharedBackground(backgroundScope, SharedBackgroundTarget.Home, revision, crop)
                        },
                        revision = sharedHome?.revision ?: 0L,
                        owner = backgroundScope?.id,
                    ),
                    unifiedBackground = SettingsBackground(
                        unifiedBackgroundSize, diary.unifiedBackground != null, diary.unifiedBackgroundUpdating,
                        diary.unifiedBackgroundError, { crop, _ -> diary.updateUnifiedBackground(crop) },
                    ),
                    timelineLabel = timeline.settings?.modeAt(clock)?.label ?: "设置",
                    reminderTimelineMode = timeline.settings?.modeAt(clock),
                    openTimeline = { openFeature(Page.TimelineSettings) },
                    appUpdate = { AppUpdateSetting(backendAddress) },
                    serviceOnline = serviceOnline,
                    backendAddress = backendAddress,
                    recentBackendAddresses = diary.recentBackendAddresses,
                    saveServer = ::saveServer,
                    accountName = cloud.profile?.let { cloud.loginUsername.ifBlank { it.nickname } },
                    nickname = cloud.profile?.nickname,
                    logout = {
                        clearRequestedFeature()
                        showBinding = false
                        calendar = false
                        cardMenu = false
                        path = arrayListOf(Page.Home.name)
                        launchNetwork { cloud.logout() }
                    },
                )
                Page.TimelineSettings -> TimelineSettingsScreen(
                    timeline.settings, clock, scheduling, ::back,
                    loading = checkingBackend || (serviceAvailable && !settingsLoadFailed),
                ) { mode ->
                    if (!scheduling) launchNetwork {
                        scheduling = true
                        try { timeline.refreshSettings(mode) } finally { scheduling = false }
                    }
                }
            }
        }
        if (showBinding && cloudMode && !cloud.bound) {
            CoupleBindingDialog(
                dismiss = { showBinding = false; clearRequestedFeature() },
                createInvite = cloud::createInvite,
                acceptInvite = cloud::acceptInvite,
                refreshProfile = cloud::refreshProfile,
            )
        }
        retake?.let { key ->
            RetakeVideoDialog(dismiss = { retake = null }, confirm = {
                retake = null
                startTimelineCamera(key)
            })
        }
        deleteVideo?.let { deletion ->
            DeleteVideoDialog(deletion.previous != null, dismiss = { deleteVideo = null }, confirm = {
                deleteVideo = null
                if (!deletingVideo) {
                    deletingVideo = true
                    launchNetwork {
                        try {
                            if (timeline.deleteVideo(deletion, userId)) {
                                notify("视频已删除")
                                refreshCheckInsNow()
                                if (serviceAvailable) launchNetwork(showError = false) {
                                    timeline.refreshMonth(YearMonth.from(deletion.video.key.date), force = true)
                                }
                            } else notify("视频删除失败")
                        } finally {
                            deletingVideo = false
                        }
                    }
                }
            })
        }
        replaceDraft?.let { key ->
            val currentRecord = timeline.mine(key, userId)
            ReplaceVideoDialog(currentRecord?.media, dismiss = { replaceDraft = null }, confirm = {
                replaceDraft = null
                syncNode(key, replaceRevision = currentRecord?.revision ?: 0L)
            })
        }
        val legacyRecord = entry.entry(person)
        if (cardMenu && cloud.bound && current == Page.Log && legacyView && legacyRecord != null) {
            LogVideoOptions(dismiss = { cardMenu = false }) {
                LogVideoOption("保存到相册") {
                    cardMenu = false
                    saveClip(legacyRecord.clip)
                }
                if (person == Person.Me) {
                    LogVideoOption("编辑心情") {
                        cardMenu = false
                        push(Page.Mood)
                    }
                    if (cloud.isPending(day) && !syncing) {
                        LogVideoOption("重试同步") {
                            cardMenu = false
                            sync(day)
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.Center).padding(12.dp)) {
            SukiNotice(it.visuals.message, success = it.visuals is UploadSuccess)
        }
        refreshNotice?.let { notice ->
            Box(Modifier.align(androidx.compose.ui.Alignment.Center).padding(12.dp)) {
                SukiNotice(notice.message)
            }
        }
    }
}
