package com.suki.diary

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    private var openLogRequest by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.DKGRAY),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.DKGRAY),
        )
        openLogRequest = intent.getBooleanExtra("openSukiLog", false)
        setContent {
            SukiTheme { SukiApp(openLogRequest = openLogRequest, consumeOpenLogRequest = { openLogRequest = false }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLogRequest = intent.getBooleanExtra("openSukiLog", false)
    }
}

private enum class Page(val requiresLogin: Boolean = true, val requiresCouple: Boolean = false) {
    Home(false), Account(false), Space(requiresCouple = true), Chat,
    Log(requiresCouple = true), Camera(requiresCouple = true), Mood(requiresCouple = true),
    Export(requiresCouple = true), Settings(requiresCouple = true);

    fun canOpen(signedIn: Boolean, bound: Boolean) = (!requiresLogin || signedIn) && (!requiresCouple || bound)
}

@Composable
private fun SukiApp(diary: DiaryState = viewModel(), cloud: CloudDiary = viewModel(), openLogRequest: Boolean = false, consumeOpenLogRequest: () -> Unit = {}) {
    val today = cloud.today
    val cloudMode = cloud.profile != null
    var path by rememberSaveable { mutableStateOf(arrayListOf(Page.Home.name)) }
    var dayKey by rememberSaveable { mutableStateOf(today.toString()) }
    var author by rememberSaveable { mutableStateOf(Person.Me.name) }
    var pendingClip by rememberSaveable { mutableStateOf<String?>(null) }
    var calendar by rememberSaveable { mutableStateOf(false) }
    var calendarScrolling by remember { mutableStateOf(false) }
    var cardMenu by rememberSaveable { mutableStateOf(false) }
    var requestedFeature by rememberSaveable { mutableStateOf<String?>(null) }
    var showBinding by rememberSaveable { mutableStateOf(false) }
    var addressLoaded by remember { mutableStateOf(false) }
    val day = LocalDate.parse(dayKey)
    val person = Person.valueOf(author)
    val visibleDays = cloud.days
    val entry = visibleDays[day] ?: Day()
    val current = Page.valueOf(path.last())
    val backendAddress = diary.mediaConnection.baseUrl
    var serviceOnline by remember(backendAddress) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val notify: (String) -> Unit = { text -> scope.launch { snackbar.showSnackbar(text, duration = SnackbarDuration.Short) } }

    fun push(page: Page) {
        if (path.last() != page.name) path = ArrayList(path + page.name)
    }
    fun pop() { if (path.size > 1) path = ArrayList(path.dropLast(1)) }
    fun showLog() { dayKey = cloud.today.toString(); push(Page.Log) }
    fun startCamera(owner: Person) { author = owner.name; push(Page.Camera) }
    fun clipFile(name: String): File? = cloud.file(name)
    fun discardPending() { pendingClip?.let { clipFile(it)?.delete() }; pendingClip = null }
    fun openFeature(page: Page) {
        if (page.requiresLogin && cloud.profile == null) {
            requestedFeature = page.name
            push(Page.Account)
            return
        }
        if (page.requiresCouple && !cloud.bound) {
            requestedFeature = page.name
            showBinding = true
            return
        }
        requestedFeature = null
        showBinding = false
        when (page) {
            Page.Log -> showLog()
            Page.Camera -> {
                showLog()
                startCamera(Person.Me)
            }
            else -> push(page)
        }
    }
    fun saveServer(address: String) {
        diary.updateMediaConnection(MediaConnection(address))
        cloud.select(address)
    }
    fun back() {
        when {
            calendar -> calendar = false
            cardMenu -> cardMenu = false
            current == Page.Account -> { requestedFeature = null; pop() }
            current == Page.Mood -> { discardPending(); pop() }
            else -> pop()
        }
    }

    var pendingGalleryWrite by remember { mutableStateOf<GalleryWrite?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    val loadMissing: (suspend (File) -> Unit)? = if (cloudMode && cloud.bound) {
        { file -> cloud.getClip(file.name); Unit }
    } else null

    fun launchNetwork(showError: Boolean = true, action: suspend () -> Unit) {
        scope.launch {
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
    }

    LaunchedEffect(diary.mediaConnection.baseUrl) {
        cloud.select(diary.mediaConnection.baseUrl)
        addressLoaded = true
        launchNetwork(showError = false) { cloud.refreshProfile() }
    }
    LaunchedEffect(openLogRequest, addressLoaded) {
        if (openLogRequest && addressLoaded) {
            requestedFeature = Page.Log.name
            openFeature(Page.Log)
            consumeOpenLogRequest()
        }
    }
    LaunchedEffect(current, backendAddress, lifecycle) {
        if (current == Page.Home && backendAddress.isNotBlank()) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    serviceOnline = MediaApi.serviceIsOnline(backendAddress)
                    delay(15_000)
                }
            }
        }
    }
    LaunchedEffect(addressLoaded, backendAddress, cloud.requiresLogin, lifecycle) {
        if (!addressLoaded || backendAddress.isBlank() || cloud.requiresLogin) return@LaunchedEffect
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
    LaunchedEffect(current, cloudMode, cloud.bound, addressLoaded, showBinding, requestedFeature) {
        if (!addressLoaded) return@LaunchedEffect
        val requested = requestedFeature?.let(Page::valueOf)
        when {
            !current.canOpen(cloudMode, cloud.bound) -> {
                calendar = false
                cardMenu = false
                path = arrayListOf(Page.Home.name)
                openFeature(if (current in setOf(Page.Mood, Page.Camera, Page.Export, Page.Settings)) Page.Log else current)
            }
            showBinding && !cloudMode -> {
                showBinding = false
                push(Page.Account)
            }
            showBinding && cloud.bound -> {
                if (current == Page.Account) pop()
                openFeature(requested ?: Page.Space)
            }
            current == Page.Account && cloudMode && requested != null && !showBinding -> {
                pop()
                openFeature(requested)
            }
        }
    }
    LaunchedEffect(cloud.requiresLogin, addressLoaded) {
        if (addressLoaded && cloud.requiresLogin && current != Page.Account) {
            push(Page.Account)
            notify(cloud.loginRequiredMessage.ifBlank { "请重新登录以恢复账号" })
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        launchNetwork(showError = false) {
            cloud.refreshProfile()
            if (cloud.bound) {
                cloud.syncDrafts()
                if (current == Page.Log || current == Page.Chat) {
                    cloud.refreshDay(day)
                    cloud.refreshMonth(YearMonth.from(day))
                }
            }
        }
    }
    LaunchedEffect(current, day, cloud.profile?.userId, cloud.profile?.coupleId) {
        if (current == Page.Log && cloud.bound) {
            launchNetwork(showError = false) { cloud.refreshDay(day) }
            launchNetwork(showError = false) { cloud.syncDrafts() }
        }
    }
    LaunchedEffect(current, day, cloud.profile?.userId, cloud.profile?.coupleId, calendarScrolling, lifecycle) {
        if ((current == Page.Log || current == Page.Chat) && cloud.bound) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    delay(15_000)
                    if (current == Page.Chat && calendarScrolling) continue
                    launchNetwork(showError = false) {
                        cloud.refreshDay(day)
                        cloud.refreshMonth(YearMonth.from(day))
                    }
                }
            }
        }
    }
    LaunchedEffect(current) { if (current != Page.Chat) calendarScrolling = false }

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
                cloud.syncDraft(date)
                notify("记录已同步")
            } finally {
                syncing = false
            }
        }
    }

    suspend fun localOrDownload(name: String): File {
        val local = clipFile(name)
        if (local?.isFile == true) return local
        if (cloudMode && cloud.bound) return cloud.getClip(name)
        throw IOException("视频不在本机")
    }

    fun saveClip(name: String) = launchNetwork { saveToGallery(GalleryWrite.Clip(localOrDownload(name))) }

    BackHandler(path.size > 1 || calendar || cardMenu, onBack = ::back)
    Box(Modifier.fillMaxSize().background(Paper).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        AnimatedContent(
            targetState = path,
            transitionSpec = {
                val forward = targetState.size >= initialState.size
                val side = if (forward) 1 else -1
                (fadeIn(tween(190)) + slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { side * it / 6 })
                    .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { -side * it / 10 })
                    .using(SizeTransform(clip = true))
            },
            contentKey = { it.last() },
            label = "screen navigation",
            modifier = Modifier.fillMaxSize(),
        ) { pagePath ->
            val page = Page.valueOf(pagePath.last())
            if (!page.canOpen(cloudMode, cloud.bound)) {
                return@AnimatedContent
            }
            when (page) {
                Page.Home -> HomeScreen(
                    diary.settings.homeShortcut,
                    onLog = { openFeature(Page.Log) }, onCamera = { openFeature(Page.Camera) },
                    onSpace = { openFeature(Page.Space) }, onChat = { openFeature(Page.Chat) },
                    onSettings = { openFeature(Page.Settings) },
                    mediaConnection = diary.mediaConnection,
                    bindingRequired = cloudMode && !cloud.bound,
                    serviceOnline = serviceOnline,
                )
                Page.Account -> AccountScreen(
                    cloud.profile, ::back, cloud::login, cloud::register, cloud::logout,
                    { openFeature(Page.Space) }, diary.mediaConnection.baseUrl, ::saveServer,
                    initialUsername = cloud.loginUsername, loginMessage = cloud.loginRequiredMessage,
                )
                Page.Space -> SpaceScreen(::back, ::showLog) {
                    showLog()
                    calendar = true
                }
                Page.Chat -> ChatScreen(
                    back = ::back,
                    profile = cloud.profile,
                    days = cloud.calendarDays,
                    selectedDate = day,
                    onDate = { date ->
                        dayKey = date.toString()
                        if (cloud.bound) launchNetwork(showError = false) { cloud.refreshDay(date) }
                    },
                    onMonth = { month -> if (cloud.bound) launchNetwork(showError = false) { cloud.refreshMonth(month) } },
                    onScrollState = { calendarScrolling = it },
                    logout = {
                        launchNetwork {
                            cloud.logout()
                            requestedFeature = null
                            showBinding = false
                            calendar = false
                            path = arrayListOf(Page.Home.name)
                        }
                    },
                )
                Page.Log -> LogScreen(
                    visibleDays, diary.settings, ::clipFile, day, ::back, { calendar = true },
                    { push(Page.Settings) }, { push(Page.Export) },
                    ::startCamera,
                    { author = it.name; cardMenu = true },
                    calendar = calendar,
                    dismissCalendar = { calendar = false },
                    onDate = { date ->
                        dayKey = date.toString()
                        calendar = false
                        if (date == day && cloud.bound) launchNetwork(showError = false) { cloud.refreshDay(date) }
                    },
                    playbackError = { notify("这段视频暂时无法播放") },
                    allowPlayback = current == Page.Log && !cardMenu,
                    calendarDays = cloud.calendarDays,
                    onMonth = { month -> if (cloud.bound) launchNetwork(showError = false) { cloud.refreshMonth(month) } },
                    recordDate = today,
                    allowPartnerRecording = false,
                    exportReady = cloud.canExport(day),
                    loadMissing = loadMissing,
                )
                Page.Camera -> CaptureScreen(cloud::newClip, ::back) { file ->
                    if (path.last() == Page.Camera.name && cloud.bound) {
                        discardPending()
                        pendingClip = file.name
                        path = ArrayList(path.dropLast(1) + Page.Mood.name)
                    } else file.delete()
                }
                Page.Mood -> {
                    val staged = pendingClip
                    val existing = entry.entry(person)
                    val file = (staged ?: existing?.clip)?.let(::clipFile)
                    MoodScreen(
                        file, existing, ::back,
                        download = { file?.let { saveClip(it.name) } },
                        playbackError = { notify("这段视频暂时无法播放") },
                        loadMissing = loadMissing,
                    ) { mood, note ->
                        val saved = cloud.bound && cloud.saveDraft(day, mood, note, staged)
                        if (saved) {
                            pendingClip = null
                            pop()
                            if (cloud.bound) sync(day)
                        } else notify("记录保存失败")
                    }
                }
                Page.Export -> {
                    val mine = entry.me
                    val partner = entry.partner
                    val show24Hours = diary.settings.show24Hours
                    val prepareCollage: (suspend () -> File)? = if (mine != null && partner != null) {
                        {
                            val first = localOrDownload(mine.clip)
                            val second = localOrDownload(partner.clip)
                            exportSukiLog(context, first, second, mine, partner, show24Hours)
                        }
                    } else null
                    ExportScreen(
                        day, entry, ::clipFile, show24Hours, ::back,
                        { notify("视频拼图暂时无法播放，请重试") }, preparePreview = prepareCollage, exporting = exporting,
                    ) {
                        if (prepareCollage != null && !exporting && cloud.canExport(day)) {
                            exporting = true
                            launchNetwork {
                                try {
                                    saveToGallery(GalleryWrite.Clip(prepareCollage(), temporary = true))
                                } finally {
                                    exporting = false
                                }
                            }
                        }
                    }
                }
                Page.Settings -> SettingsScreen(diary.settings, diary::updateSettings, ::back)
            }
        }
        if (showBinding && cloudMode && !cloud.bound) {
            CoupleBindingDialog(
                dismiss = { showBinding = false; requestedFeature = null },
                createInvite = cloud::createInvite,
                acceptInvite = cloud::acceptInvite,
                refreshProfile = cloud::refreshProfile,
            )
        }
        if (cardMenu && cloud.bound && current == Page.Log) {
            val record = entry.entry(person)
            val canEdit = person == Person.Me
            SukiDialog(
                title = "${person.title}的记录",
                dismiss = { cardMenu = false },
                button = if (canEdit) "重新拍摄" else "保存到相册",
                confirm = {
                    cardMenu = false
                    if (canEdit) startCamera(person) else record?.let { saveClip(it.clip) }
                },
                cancelLabel = if (canEdit) "编辑心情" else "关闭",
                cancel = { cardMenu = false; if (canEdit) push(Page.Mood) },
            ) {
                if (canEdit && record != null) {
                    if (cloud.bound && cloud.isPending(day)) {
                        Primary(if (syncing) "同步中…" else "重试同步",
                            { cardMenu = false; sync(day) }, Modifier.fillMaxWidth(), enabled = !syncing, quiet = true)
                    }
                    Primary(
                        "保存到相册", { cardMenu = false; saveClip(record.clip) }, Modifier.fillMaxWidth(), quiet = true,
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(12.dp)) {
            SukiNotice(it.visuals.message)
        }
    }
}
