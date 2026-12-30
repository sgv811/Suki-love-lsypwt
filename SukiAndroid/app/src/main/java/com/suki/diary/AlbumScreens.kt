package com.suki.diary

import android.Manifest
import android.app.DatePickerDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val AlbumPickLimit = 30
private const val AlbumPhotoColumns = 3
private val AlbumTimelineDate = DateTimeFormatter.ofPattern("uuuu年MM月dd日", Locale.ROOT)
private data class AlbumImport(val uris: List<Uri>, val capture: File? = null)
private enum class AlbumDestination { Library, Detail, Upload }

private data class AlbumFrame(
    val albumId: String?,
    val albumName: String?,
    val library: AlbumLibrary?,
    val photos: List<AlbumPhoto>,
    val page: Int,
    val total: Int,
    val drafts: List<AlbumDraft>,
    val useToday: Boolean,
    val editing: Boolean,
    val selected: Set<String>,
    val error: String,
    val loading: Boolean,
) {
    val destination = when {
        drafts.isNotEmpty() -> AlbumDestination.Upload
        albumId != null -> AlbumDestination.Detail
        else -> AlbumDestination.Library
    }
}
private val DraftSaver = listSaver<List<AlbumDraft>, String>(
    save = { drafts -> drafts.flatMap { listOf(it.id, it.file.path, it.date.toString()) } },
    restore = { values -> values.chunked(3).map { (id, path, date) -> AlbumDraft(id, File(path), LocalDate.parse(date)) } },
)

@Composable
internal fun AlbumScreen(
    cloud: CloudDiary, back: () -> Unit, onUploaded: (String) -> Unit,
    networkAvailable: Boolean, checkingConnection: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember(cloud, cloud.albumCacheScope) { AlbumApi(cloud) }
    var library by remember(api) { mutableStateOf(api.cachedLibrary()) }
    var albumId by rememberSaveable { mutableStateOf<String?>(null) }
    val initialPage = remember(api) { albumId?.let(api::cachedPhotos) }
    var photos by remember(api) { mutableStateOf(initialPage?.photos.orEmpty()) }
    var page by remember(api) { mutableIntStateOf(initialPage?.page ?: 0) }
    var total by remember(api) { mutableIntStateOf(initialPage?.total ?: 0) }
    var thumbnailRevision by remember { mutableIntStateOf(0) }
    var drafts by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(emptyList<AlbumDraft>()) }
    var todayOverride by rememberSaveable { mutableStateOf(false) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<AlbumImport?>(null) }
    var preview by remember { mutableStateOf<AlbumPhoto?>(null) }
    var nameEditor by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf<String?>(null) }
    var uploadPercent by remember { mutableIntStateOf(0) }
    var batchSize by remember { mutableIntStateOf(0) }
    var batchIndex by remember { mutableIntStateOf(0) }
    var uploadFailed by rememberSaveable { mutableStateOf(false) }
    var refreshPending by remember(api) { mutableStateOf(true) }
    var refreshJob by remember(api) { mutableStateOf<Job?>(null) }
    var refreshingAlbum by remember(api) { mutableStateOf<String?>(null) }
    val album = library?.albums?.find { it.id == albumId }

    fun applyPhotoPage(id: String, result: AlbumPhotoPage) {
        photos = result.photos
        total = result.total
        page = result.page
        api.cachePhotos(id, result)
    }

    suspend fun refreshPhotos(id: String) {
        val result = api.refreshPhotos(id, page, photos.lastOrNull())
        if (albumId != id) return
        val current = result.photos.mapTo(hashSetOf()) { it.id }
        val last = result.photos.lastOrNull()
        val missing = photos.filter { photo ->
            photo.id !in current && (result.photos.size == result.total ||
                last != null && AlbumPhotoOrder.compare(photo, last) <= 0)
        }
        val removedIds = missing.mapTo(hashSetOf()) { it.id }
        applyPhotoPage(id, result)
        if (preview?.id in removedIds) preview = null
        selected = selected - removedIds
        thumbnailRevision++
        for (photo in missing) api.forgetPhoto(id, photo.id)
    }

    suspend fun loadMore(id: String) {
        val result = api.photos(id, page + 1)
        if (albumId != id) return
        val combined = (photos + result.photos).distinctBy { it.id }.sortedWith(AlbumPhotoOrder)
        applyPhotoPage(id, result.copy(photos = combined))
    }

    fun imageAccessLost() {
        api.clearLists()
        library = null
        photos = emptyList()
        preview = null
        selected = emptySet()
        page = 0
        total = 0
    }

    suspend fun runOperation(action: suspend () -> Unit) {
        try {
            action()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is MediaRequestException && failure.status in setOf(401, 403)) {
                imageAccessLost()
            }
            error = failure.albumMessage()
        }
    }

    fun work(action: suspend () -> Unit) {
        if (busy) return
        refreshJob?.cancel()
        refreshJob = null
        busy = true
        error = ""
        scope.launch {
            try {
                runOperation(action)
            } finally {
                busy = false
            }
        }
    }

    fun refresh(includeLibrary: Boolean = true): Job? {
        val id = albumId
        if (busy) return null
        refreshJob?.takeIf { refreshingAlbum == id }?.let { return it }
        refreshJob?.cancel()
        error = ""
        val request = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runOperation {
                    if (includeLibrary) {
                        val updated = api.library()
                        if (albumId != id) return@runOperation
                        library = updated
                        if (id == null) thumbnailRevision++
                    }
                    if (id != null) {
                        if (library?.albums?.none { it.id == id } == true) {
                            albumId = null
                            photos = emptyList()
                            preview = null
                            selected = emptySet()
                            page = 0
                            total = 0
                        } else refreshPhotos(id)
                    }
                }
            } finally {
                if (refreshJob === coroutineContext[Job]) refreshJob = null
            }
        }
        refreshingAlbum = id
        refreshJob = request
        request.start()
        return request
    }

    fun import(uris: List<Uri>, capture: File?) {
        if (uris.isEmpty()) {
            capture?.delete()
            return
        }
        work {
            val imported = mutableListOf<AlbumDraft>()
            val available = library?.let { it.capacity - it.used } ?: AlbumPickLimit
            val slots = (minOf(AlbumPickLimit, available) - drafts.size).coerceAtLeast(0)
            val skipped = (uris.size - slots).coerceAtLeast(0)
            var failed = 0
            try {
                val today = cloud.today
                withContext(Dispatchers.IO) {
                    for (uri in uris.take(slots)) {
                        ensureActive()
                        try {
                            imported.add(stageAlbumPhoto(context, uri, today))
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (_: Exception) {
                            failed++
                        }
                    }
                }
                drafts = drafts + imported
                if (failed > 0) error = "有 ${failed} 张照片未能导入"
                if (skipped > 0) {
                    val limit = if (available < AlbumPickLimit) "相册剩余容量不足" else "每批最多上传 ${AlbumPickLimit} 张"
                    error = listOfNotNull(error.takeIf { it.isNotEmpty() }, "$limit，${skipped} 张未添加").joinToString("。")
                }
            } catch (failure: CancellationException) {
                imported.forEach { it.file.delete() }
                throw failure
            } finally {
                capture?.delete()
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(AlbumPickLimit)) {
        if (it.isNotEmpty()) pendingImport = AlbumImport(it)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val capture = cameraPath?.let(::File)
        cameraPath = null
        if (capture != null) pendingImport = AlbumImport(if (saved) listOf(Uri.fromFile(capture)) else emptyList(), capture)
    }

    LaunchedEffect(pendingImport, busy) {
        val selection = pendingImport
        if (selection != null && !busy) {
            pendingImport = null
            import(selection.uris, selection.capture)
        }
    }

    fun takePhoto() {
        try {
            val directory = File(context.cacheDir, "album-camera").apply { mkdirs() }
            val file = File.createTempFile("capture-", ".jpg", directory)
            cameraPath = file.path
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.album-files", file))
        } catch (_: Exception) {
            cameraPath?.let { File(it).delete() }
            cameraPath = null
            error = "无法打开系统相机"
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) takePhoto() else error = "开启相机权限后即可拍摄照片"
    }

    fun returnFromPage() {
        if (busy) return
        error = ""
        when {
            drafts.isNotEmpty() -> {
                drafts.forEach { it.file.delete() }
                drafts = emptyList()
                uploadFailed = false
                todayOverride = false
            }
            editing -> { editing = false; selected = emptySet() }
            albumId != null -> {
                albumId = null; photos = emptyList(); page = 0; total = 0
                if (networkAvailable) refresh()
            }
            else -> back()
        }
    }

    fun upload() {
        val id = albumId ?: return
        work {
            val today = cloud.today
            val failures = mutableListOf<String>()
            try {
                val batch = drafts
                batchSize = batch.size
                for ((index, draft) in batch.withIndex()) {
                    batchIndex = index + 1
                    uploading = draft.id
                    uploadPercent = 0
                    try {
                        api.upload(id, draft, if (todayOverride) today else draft.date) { uploadPercent = it }
                        drafts = drafts.filterNot { it.id == draft.id }
                        draft.file.delete()
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Exception) {
                        failures += failure.albumMessage()
                        if (failure is MediaRequestException && failure.code in setOf("ALBUM_FULL", "LOGIN_REQUIRED")) break
                    }
                }
                error = if (failures.isEmpty()) "" else "还有 ${drafts.size} 张待上传。${failures.first()}"
                val saved = batchSize - drafts.size
                uploadFailed = failures.isNotEmpty()
                if (saved > 0) onUploaded("已将 ${saved} 张照片存入相册")
                if (drafts.isEmpty()) todayOverride = false
                uploading = null
                library = api.library()
                refreshPhotos(id)
            } finally {
                uploading = null
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { refreshPending = true }
    LaunchedEffect(refreshPending, busy, networkAvailable) {
        if (!networkAvailable) {
            refreshPending = true
            refreshJob?.cancel()
        } else if (refreshPending && !busy) {
            refreshPending = false
            refresh()
        }
    }
    LaunchedEffect(api) {
        cloud.albumImages.prune()
        withContext(Dispatchers.IO) {
            val stale = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
            for (folder in listOf("album-drafts", "album-camera")) {
                File(context.cacheDir, folder).listFiles()?.forEach { if (it.lastModified() < stale) it.delete() }
            }
        }
    }
    BackHandler { returnFromPage() }

    val target = AlbumFrame(albumId, album?.name, library, photos, page, total, drafts, todayOverride,
        editing, selected, error, checkingConnection || networkAvailable && (refreshPending || refreshJob != null))
    AnimatedContent(
        targetState = target,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentKey = { it.destination },
        transitionSpec = {
            val direction = if (targetState.destination > initialState.destination) 1 else -1
            stackPageTransition(direction).using(null)
        },
        label = "相册页面切换",
    ) { frame ->
        val activePage = frame.destination == target.destination
        val controlsBusy = busy || !activePage
        val title = when (frame.destination) {
            AlbumDestination.Upload -> "上传相册"
            AlbumDestination.Detail -> frame.albumName ?: "相册"
            AlbumDestination.Library -> "恋爱相册"
        }
        val detailId = frame.albumId?.takeIf { frame.destination == AlbumDestination.Detail }
        AlbumPage(title, back = { if (activePage) returnFromPage() }, refreshAlbumId = detailId,
            refreshEnabled = networkAvailable && !controlsBusy && !frame.editing && pendingImport == null && preview == null,
            refreshAlbum = { id ->
                val request = refresh()
                request?.join()
                request != null && !request.isCancelled && albumId == id && error.isEmpty()
            }, actions = {
            when {
                frame.destination == AlbumDestination.Upload -> Unit
                frame.albumId == null -> AlbumToolbarAction("新建", enabled = !controlsBusy, plus = true) { renaming = false; nameEditor = "" }
                frame.editing -> AlbumToolbarAction("完成", enabled = !controlsBusy, click = ::returnFromPage)
                else -> AlbumToolbarAction("编辑", enabled = !controlsBusy && frame.albumName != null) { editing = true }
            }
            if (frame.albumId != null && !frame.editing) {
                val available = frame.library?.let { it.capacity - it.used } ?: 0
                fun addPhoto(action: () -> Unit) {
                    when {
                        available <= drafts.size -> error = "相册剩余容量不足"
                        drafts.size >= AlbumPickLimit -> error = "每批最多上传 ${AlbumPickLimit} 张"
                        else -> action()
                    }
                }
                AlbumAddPhotoMenu(
                    enabled = !controlsBusy && pendingImport == null && frame.albumName != null,
                    pick = { addPhoto { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
                    capture = { addPhoto {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            takePhoto()
                        } else permission.launch(Manifest.permission.CAMERA)
                    } },
                )
            }
        }) {
            if (frame.error.isNotEmpty()) Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    .promptSurface(RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(frame.error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                if (frame.destination == AlbumDestination.Library) TextButton(onClick = { refresh() }, enabled = !controlsBusy) { Text("刷新", color = LogOrange) }
            }

            when {
                frame.destination == AlbumDestination.Upload -> AlbumUploadContent(
                    frame.drafts, cloud.today, frame.useToday, { todayOverride = it }, controlsBusy, uploading, { uploadPercent }, ::upload,
                    batchIndex = batchIndex, batchSize = batchSize, retry = uploadFailed,
                    changeDate = { draft ->
                        DatePickerDialog(context, R.style.Theme_Suki_DatePicker, { _, year, month, day ->
                            drafts = drafts.map {
                                if (it.id == draft.id) it.copy(date = LocalDate.of(year, month + 1, day)) else it
                            }
                        }, draft.date.year, draft.date.monthValue - 1, draft.date.dayOfMonth).show()
                    },
                ) { draft, modifier ->
                    val bitmap by produceState<Bitmap?>(null, draft.file) {
                        value = withContext(Dispatchers.IO) { localAlbumThumbnail(draft.file) }
                    }
                    val thumbnail = bitmap
                    if (thumbnail == null) Spacer(modifier.loadingFill())
                    else Image(thumbnail.asImageBitmap(), "待上传照片", modifier, contentScale = ContentScale.Crop)
                }
                frame.error.isEmpty() && frame.loading &&
                    (frame.albumId == null && frame.library == null || frame.albumId != null && frame.page == 0) -> {
                    LoadingPlaceholder(Modifier.padding(16.dp))
                }
                frame.albumId == null && frame.library == null && frame.error.isEmpty() -> {
                    Text("暂无本地相册缓存", Modifier.padding(16.dp), color = Muted)
                }
                frame.albumId == null -> AlbumLibraryContent(frame.library, controlsBusy,
                    create = { renaming = false; nameEditor = "" },
                    open = { item ->
                        albumId = item.id
                        val cached = api.cachedPhotos(item.id)
                        photos = cached?.photos.orEmpty()
                        page = cached?.page ?: 0
                        total = cached?.total ?: 0
                        if (networkAvailable) refresh(includeLibrary = refreshJob != null)
                    },
                ) { item, coverId, modifier ->
                    RemoteAlbumImage(api, item.id, coverId, true, modifier, "相册封面", thumbnailRevision, networkAvailable)
                }
                else -> {
                    AlbumPhotoContent(frame.photos, frame.total, loaded = frame.page > 0, controlsBusy, frame.editing, frame.selected,
                        open = { photo ->
                            if (editing) selected = if (photo.id in selected) selected - photo.id else selected + photo.id
                            else preview = photo
                        },
                        loadMore = { if (activePage && networkAvailable) work { loadMore(frame.albumId) } },
                        refreshing = refreshJob != null,
                        prefetchPhoto = if (activePage && networkAvailable) ({ photo -> api.photo(photo.albumId, photo.id, thumbnail = true) }) else null,
                    ) { photo, modifier ->
                        RemoteAlbumImage(api, photo.albumId, photo.id, true, modifier, "相册照片", thumbnailRevision, networkAvailable)
                    }
                    if (frame.editing) Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { renaming = true; nameEditor = frame.albumName }, enabled = !controlsBusy) { Text("修改相册名称", color = Ink) }
                        Primary("删除（${frame.selected.size}）", { confirmDelete = true }, enabled = frame.selected.isNotEmpty() && !controlsBusy)
                    }
                }
            }
        }
    }

    nameEditor?.let { name ->
        AlbumNameDialog(renaming, name, busy, error, dismiss = { if (!busy) nameEditor = null },
            change = { nameEditor = it },
            confirm = {
                work {
                    val creating = !renaming
                    if (!creating) api.rename(requireNotNull(albumId), name.trim())
                    else albumId = api.create(name.trim()).id
                    nameEditor = null
                    editing = false
                    selected = emptySet()
                    library = api.library()
                    if (creating) albumId?.let { refreshPhotos(it) }
                }
            })
    }

    if (confirmDelete) SukiDialog(title = "删除选中的照片？", dismiss = { confirmDelete = false },
        button = "删除", cancelLabel = "取消", confirm = {
            confirmDelete = false
            albumId?.let { id ->
                work {
                    try {
                        for (photo in selected) {
                            api.delete(id, photo)
                            photos = photos.filterNot { it.id == photo }
                            total = (total - 1).coerceAtLeast(0)
                            selected = selected - photo
                        }
                    } finally {
                        refreshPhotos(id)
                        library = api.library()
                    }
                    editing = false
                }
            }
        })

    preview?.let { photo ->
        AlbumPhotoDialog(photo.date, dismiss = { preview = null }) { modifier ->
            RemoteAlbumImage(api, photo.albumId, photo.id, false,
                modifier, "照片预览", networkAvailable = networkAvailable)
        }
    }
}

@Composable
internal fun AlbumPhotoDialog(date: LocalDate, dismiss: () -> Unit, image: @Composable (Modifier) -> Unit) {
    SukiDialog(title = date.toString(), dismiss = dismiss, button = "关闭") {
        val height = minOf(420.dp, (LocalConfiguration.current.screenHeightDp * .52f).dp)
        image(Modifier.fillMaxWidth().height(height))
    }
}

@Composable
internal fun AlbumNameDialog(
    renaming: Boolean, name: String, busy: Boolean, error: String,
    dismiss: () -> Unit, change: (String) -> Unit, confirm: () -> Unit,
) {
    SukiDialog(title = if (renaming) "修改相册名称" else "新建相册", dismiss = dismiss,
        button = "保存", cancelLabel = "取消", enabled = name.isNotBlank() && !busy, confirm = confirm) {
        OutlinedTextField(value = name, onValueChange = { if (it.codePointCount(0, it.length) <= 80) change(it) },
            modifier = Modifier.fillMaxWidth(), label = { Text("相册名称") }, singleLine = true, enabled = !busy,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = PromptFieldFill,
                unfocusedContainerColor = PromptFieldFill,
                disabledContainerColor = PromptFieldFill,
                focusedBorderColor = AlbumActionColor,
                unfocusedBorderColor = PromptFieldOutline,
                focusedLabelColor = LogOrange,
                unfocusedLabelColor = LogMuted,
                cursorColor = LogOrange,
            ))
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun AlbumPage(
    title: String,
    back: () -> Unit,
    modifier: Modifier = Modifier,
    refreshAlbumId: String? = null,
    refreshEnabled: Boolean = false,
    refreshAlbum: (suspend (String) -> Boolean)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp)) {
            BackButton(back, Modifier.align(Alignment.CenterStart).size(40.dp).albumPanel(22.dp, 5.dp))
            Text(title, Modifier.align(Alignment.Center).padding(horizontal = 94.dp), color = LogInk,
                fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
        if (refreshAlbumId != null && refreshAlbum != null) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SukiPullRefresh(refreshAlbumId, subject = "相册", enabled = refreshEnabled,
                    refresh = { refreshAlbum(refreshAlbumId) },
                ) {
                    Column(Modifier.matchParentSize(), content = content)
                }
            }
        } else content()
    }
}

@Composable
private fun ColumnScope.AlbumLibraryContent(
    library: AlbumLibrary?,
    busy: Boolean,
    create: () -> Unit,
    open: (AlbumCover) -> Unit,
    coverImage: @Composable (AlbumCover, String, Modifier) -> Unit,
) {
    if (library == null) return
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val top = (maxHeight * .09f).coerceAtMost(54.dp)
        val cardWidth = minOf(maxWidth * .68f, (maxHeight - top - 16.dp).coerceAtLeast(0.dp) / 1.43f, 320.dp)
        val inset = minOf(maxWidth * .115f, (maxWidth - cardWidth) / 2)
        val topPadding = (top - 10.dp).coerceAtLeast(0.dp)
        val maxCoverHeight = (maxHeight - topPadding - 24.dp - 108.dp).coerceAtLeast(1.dp)
        LazyRow(Modifier.fillMaxWidth().padding(top = topPadding),
            contentPadding = PaddingValues(start = inset, end = inset, top = 10.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            items(library.albums, key = { it.id }) { item ->
                CoverCard(item, cardWidth, maxCoverHeight, !busy, { open(item) }, coverImage)
            }
            item(key = "create-album") {
                CoverCard(null, cardWidth, maxCoverHeight, !busy, create, coverImage)
            }
        }
    }
    AlbumCapacity(library.used, library.capacity)
}

@Composable
private fun ColumnScope.AlbumPhotoContent(
    photos: List<AlbumPhoto>,
    total: Int,
    loaded: Boolean,
    busy: Boolean,
    editing: Boolean,
    selected: Set<String>,
    open: (AlbumPhoto) -> Unit,
    loadMore: () -> Unit,
    refreshing: Boolean = false,
    prefetchPhoto: (suspend (AlbumPhoto) -> Unit)? = null,
    photoImage: @Composable (AlbumPhoto, Modifier) -> Unit,
) {
    if (photos.isEmpty() && loaded && !busy) {
        Text("相册里还没有照片", Modifier.padding(18.dp), color = Muted)
    }
    val grid = rememberLazyGridState()
    val groups = remember(photos) { photos.groupBy { it.date } }
    if (prefetchPhoto != null) {
        val latestPrefetch by rememberUpdatedState(prefetchPhoto)
        val slots = remember(groups) { groups.values.flatMap { listOf(null) + it } }
        LaunchedEffect(grid, slots) {
            snapshotFlow {
                val visible = grid.layoutInfo.visibleItemsInfo
                (visible.firstOrNull()?.index ?: 0)..(visible.lastOrNull()?.index ?: -1)
            }.collectLatest { visible ->
                if (visible.isEmpty()) return@collectLatest
                delay(120)
                // Warm only adjacent thumbnails. The grid owns composition of the visible cards.
                for (index in visible.last + 1..visible.last + AlbumPhotoColumns) {
                    slots.getOrNull(index)?.let { warmThumbnail(it, latestPrefetch) }
                }
                for (index in visible.first - 1 downTo visible.first - AlbumPhotoColumns) {
                    slots.getOrNull(index)?.let { warmThumbnail(it, latestPrefetch) }
                }
            }
        }
    }
    LazyVerticalGrid(GridCells.Fixed(AlbumPhotoColumns), Modifier.weight(1f), state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.forEach { (date, group) ->
            item(key = date, span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.padding(top = if (date == photos.firstOrNull()?.date) 0.dp else 11.dp, bottom = 1.dp)
                        .background(LogPeach.copy(alpha = .84f), CircleShape).padding(horizontal = 11.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    LogIcon(R.drawable.log_calendar, LogControlInk, Modifier.size(19.dp))
                    Text(AlbumTimelineDate.format(date), color = LogInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            items(group, key = { it.id }) { photo ->
                val checked = photo.id in selected
                Column(Modifier.fillMaxWidth().albumPanel(15.dp, 5.dp)
                    .clickable(enabled = !busy) { open(photo) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(1.dp).clip(RoundedCornerShape(14.dp))) {
                        photoImage(photo, Modifier.matchParentSize())
                    }
                    if (editing) Text(if (checked) "✓ 已选" else "选择", Modifier.fillMaxWidth()
                        .background(if (checked) LogPeach else Color.Transparent).padding(horizontal = 7.dp, vertical = 4.dp),
                        color = if (checked) LogOrange else LogInk, fontSize = 12.sp)
                }
            }
        }
        if (photos.size < total) item(span = { GridItemSpan(maxLineSpan) }) {
            TextButton(onClick = loadMore, enabled = !busy && !refreshing) { Text("加载更多", color = Ink) }
        }
    }
}

private suspend fun warmThumbnail(photo: AlbumPhoto, prefetch: suspend (AlbumPhoto) -> Unit) {
    try {
        prefetch(photo)
    } catch (failure: CancellationException) {
        throw failure
    } catch (_: Exception) {
        // Visible tiles make their own request if the warm-up failed.
    }
}

@Composable
private fun ColumnScope.AlbumUploadContent(
    drafts: List<AlbumDraft>,
    today: LocalDate,
    todayOverride: Boolean,
    setTodayOverride: (Boolean) -> Unit,
    busy: Boolean,
    uploading: String?,
    uploadPercent: () -> Int,
    upload: () -> Unit,
    changeDate: (AlbumDraft) -> Unit,
    batchIndex: Int = 0,
    batchSize: Int = 0,
    retry: Boolean = false,
    draftImage: @Composable (AlbumDraft, Modifier) -> Unit,
) {
    if (uploading != null) {
        AlbumTransferProgress(batchIndex, batchSize, uploadPercent)
    } else {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 6.dp)
                .albumPanel(18.dp, 5.dp).padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).background(LogPeach, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                LogIcon(R.drawable.log_calendar, LogOrange, Modifier.size(18.dp))
            }
            Text("上传后，照片按拍摄日期排序", color = LogControlInk, fontSize = 13.sp)
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(drafts, key = { it.id }) { draft ->
            Row(Modifier.fillMaxWidth().albumPanel(18.dp, 5.dp).padding(9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.size(74.dp).clip(RoundedCornerShape(12.dp)).background(LogPeach)) {
                    draftImage(draft, Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("拍摄时间", color = LogMuted, fontSize = 12.sp)
                    Text(AlbumTimelineDate.format(if (todayOverride) today else draft.date), color = LogInk,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                CompositionLocalProvider(LocalPeachControls provides true) {
                    Primary("修改", { changeDate(draft) }, enabled = !busy && !todayOverride, quiet = true)
                }
            }
        }
    }
    val label = when {
        uploading != null -> "上传中"
        retry -> "重试剩余 ${drafts.size} 张"
        else -> "上传 ${drafts.size} 张照片"
    }
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
        .albumPanel(21.dp, 7.dp).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = todayOverride, onCheckedChange = setTodayOverride, enabled = !busy,
                colors = CheckboxDefaults.colors(checkedColor = LogOrange, uncheckedColor = LogMuted))
            Text("将本次上传的拍摄时间统一为今天", color = LogInk, fontSize = 13.sp)
        }
        CompositionLocalProvider(LocalPeachControls provides true) {
            Primary(label, upload, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }
}

@Preview(name = "恋爱相册 · 首页", widthDp = 360, heightDp = 780)
@Composable
private fun AlbumLibraryPreview() = SukiTheme {
    val album = AlbumCover("sample-album", "周末散步", 2, "sample-cover")
    AlbumPage("恋爱相册", back = {}, modifier = Modifier.sukiPageBackground(), actions = {
        AlbumToolbarAction("新建", plus = true, click = {})
    }) {
        AlbumLibraryContent(AlbumLibrary(listOf(album), 2, 1000), busy = false, create = {}, open = {}) { _, _, modifier ->
            AlbumPreviewImage(R.drawable.sk_pet_photo, modifier)
        }
    }
}

@Preview(name = "恋爱相册 · 详情", widthDp = 360, heightDp = 780)
@Composable
private fun AlbumDetailPreview() = SukiTheme {
    val day = LocalDate.of(2026, 11, 18)
    val photos = listOf(AlbumPhoto("first", "sample-album", day, Instant.EPOCH),
        AlbumPhoto("second", "sample-album", day, Instant.EPOCH))
    AlbumPage("周末散步", back = {}, modifier = Modifier.sukiPageBackground(), actions = {
        AlbumToolbarAction("编辑", click = {})
        AlbumAddPhotoMenu(enabled = true, pick = {}, capture = {})
    }) {
        AlbumPhotoContent(photos, photos.size, loaded = true, busy = false, editing = false, selected = emptySet(),
            open = {}, loadMore = {}) { photo, modifier ->
            AlbumPreviewImage(if (photo.id == "first") R.drawable.sk_pet_photo else R.drawable.sk_pet_portrait, modifier)
        }
    }
}

@Preview(name = "恋爱相册 · 上传确认", widthDp = 360, heightDp = 780)
@Composable
private fun AlbumUploadPreview() = SukiTheme {
    val day = LocalDate.of(2026, 11, 18)
    val draft = AlbumDraft("sample-draft", File("preview.jpg"), day)
    var todayOverride by remember { mutableStateOf(false) }
    AlbumPage("上传相册", back = {}, modifier = Modifier.sukiPageBackground(), actions = {
        AlbumAddPhotoMenu(enabled = true, pick = {}, capture = {})
    }) {
        AlbumUploadContent(listOf(draft), day.plusDays(1), todayOverride, { todayOverride = it },
            busy = false, uploading = null, uploadPercent = { 0 }, upload = {}, changeDate = {}) { _, modifier ->
            AlbumPreviewImage(R.drawable.sk_pet_photo, modifier)
        }
    }
}

@Composable
private fun AlbumTransferProgress(index: Int, total: Int, readPercent: () -> Int) {
    val percent = readPercent()
    TransferProgress(
        if (percent < 100) "正在发送第 $index / $total 张" else "正在保存第 $index / $total 张",
        percent.takeIf { it < 100 },
    )
}

@Composable
private fun AlbumPreviewImage(resId: Int, modifier: Modifier) {
    Image(painterResource(resId), contentDescription = "示例照片", modifier = modifier, contentScale = ContentScale.Crop)
}

@Composable
internal fun AlbumAddPhotoMenu(
    enabled: Boolean, pick: () -> Unit, capture: () -> Unit, initiallyExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    FloatingOptionMenu(
        expanded = enabled && expanded,
        options = listOf("从相册选取", "拍摄照片"),
        dismiss = { expanded = false },
        choose = { index ->
            expanded = false
            if (index == 0) pick() else capture()
        },
        focusable = true, modifier = Modifier, minMenuWidth = 176.dp, alignEnd = true,
        leadingIcon = { index ->
            LogIcon(if (index == 0) R.drawable.settings_photo else R.drawable.log_camera, LogOrange, Modifier.size(20.dp))
        },
    ) {
        AlbumToolbarAction(null, enabled = enabled, plus = true) { expanded = !expanded }
    }
}

@Composable
private fun CoverCard(album: AlbumCover?, width: androidx.compose.ui.unit.Dp, maxCoverHeight: androidx.compose.ui.unit.Dp,
                      enabled: Boolean, open: () -> Unit,
                      coverImage: @Composable (AlbumCover, String, Modifier) -> Unit) {
    val horizontalPadding = 17.dp
    val coverHeight = ((width - horizontalPadding * 2).coerceAtLeast(1.dp) / .75f).coerceAtMost(maxCoverHeight)
    Column(Modifier.width(width).albumPanel(25.dp, 11.dp)
        .clickable(enabled = enabled, onClick = open)
        .padding(start = horizontalPadding, top = 17.dp, end = horizontalPadding, bottom = 19.dp)) {
        val frame = Modifier.fillMaxWidth().height(coverHeight).clip(RoundedCornerShape(18.dp))
        val cover = album?.coverId
        if (album != null && cover != null) {
            coverImage(album, cover, frame)
        } else {
            Box(frame.background(Brush.verticalGradient(listOf(Color(0xFFD6D9ED), Color(0xFFFFE0D1), Color(0xFFF2D6C6)))),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(44.dp).background(PromptFieldFill.copy(alpha = .76f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (album == null) Text("+", color = LogOrange, fontSize = 27.sp)
                    else LogIcon(R.drawable.settings_photo, LogControlInk, Modifier.size(24.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 13.dp, start = 2.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(album?.name ?: "新建相册", color = LogInk, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    LogIcon(R.drawable.settings_photo, LogMuted, Modifier.size(16.dp))
                    Text("${album?.count ?: 0} 张", color = LogMuted, fontSize = 14.sp)
                }
            }
            Box(Modifier.size(34.dp).background(LogPeach.copy(alpha = .65f), CircleShape),
                contentAlignment = Alignment.Center) {
                LogIcon(R.drawable.log_chevron, LogOrange, Modifier.size(17.dp).graphicsLayer { rotationZ = -90f })
            }
        }
    }
}

@Composable
private fun RemoteAlbumImage(api: AlbumApi, album: String, id: String, thumbnail: Boolean,
                             modifier: Modifier, label: String, revision: Int = 0, networkAvailable: Boolean) {
    var bitmap by remember(api, album, id, thumbnail) {
        mutableStateOf(api.memoryPhoto(album, id, thumbnail)
            ?: if (thumbnail) null else api.memoryPhoto(album, id, thumbnail = true))
    }
    var failed by remember(api, album, id, thumbnail) { mutableStateOf(false) }
    var retry by remember(api, album, id, thumbnail) { mutableIntStateOf(0) }
    LaunchedEffect(api, album, id, thumbnail, retry, revision, networkAvailable) {
        failed = false
        val preview = if (!thumbnail && bitmap == null) launch {
            val cached = api.cachedThumbnail(album, id)
            if (bitmap == null) bitmap = cached
        } else null
        try {
            if (networkAvailable) {
                bitmap = api.photo(album, id, thumbnail)
                preview?.cancel()
            } else {
                api.cachedPhoto(album, id, thumbnail)?.let { cached -> bitmap = cached }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            failed = true
        }
    }
    val image = bitmap
    Box(modifier.background(HouseFloor), contentAlignment = Alignment.Center) {
        if (image != null) {
            if (thumbnail) Image(image.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else key(album, id) { ZoomableAlbumImage(image, label, Modifier.matchParentSize()) }
        } else if (!failed && networkAvailable) {
            Spacer(Modifier.matchParentSize().loadingFill())
        } else if (thumbnail || !failed) {
            Sticker(R.drawable.sk_camera, Modifier.size(22.dp), label)
        }
        if (!thumbnail && failed) {
            Primary("重新加载", { retry++ }, Modifier.align(Alignment.BottomCenter).padding(8.dp), quiet = true)
        }
    }
}

@Composable
private fun ZoomableAlbumImage(image: Bitmap, label: String, modifier: Modifier) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val aspect = image.width.toFloat() / image.height

    fun transform(pivot: Offset, pan: Offset, nextZoom: Float) {
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val focal = pivot - center
        val ratio = nextZoom / zoom
        val nextOffset = focal + (offset - focal) * ratio + pan
        offset = constrainPhotoOffset(nextOffset, viewport, aspect, nextZoom)
        zoom = nextZoom
    }

    Box(
        modifier.clipToBounds().onSizeChanged { viewport = it }
            .pointerInput(viewport, aspect) {
                detectTransformGestures { centroid, pan, zoomChange, _ ->
                    transform(centroid, pan, (zoom * zoomChange).coerceIn(1f, 5f))
                }
            }
            .pointerInput(viewport, aspect) {
                detectTapGestures(onDoubleTap = { pivot ->
                    transform(pivot, Offset.Zero, if (zoom > 1f) 1f else 2.5f)
                })
            }
            .semantics {
                customActions = listOf(CustomAccessibilityAction(if (zoom > 1f) "恢复原大小" else "放大照片") {
                    val center = Offset(viewport.width / 2f, viewport.height / 2f)
                    transform(center, Offset.Zero, if (zoom > 1f) 1f else 2.5f)
                    true
                })
            },
    ) {
        Image(image.asImageBitmap(), label, Modifier.matchParentSize().graphicsLayer {
            val translation = constrainPhotoOffset(offset, viewport, aspect, zoom)
            scaleX = zoom
            scaleY = zoom
            translationX = translation.x
            translationY = translation.y
        }, contentScale = ContentScale.Fit)
    }
}

private fun constrainPhotoOffset(offset: Offset, viewport: IntSize, aspect: Float, zoom: Float): Offset {
    val width = minOf(viewport.width.toFloat(), viewport.height * aspect)
    val height = width / aspect
    val maxX = ((width * zoom - viewport.width) / 2).coerceAtLeast(0f)
    val maxY = ((height * zoom - viewport.height) / 2).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

private fun Exception.albumMessage() =
    (this as? MediaRequestException)?.message ?: "操作失败，请检查连接后重试"
