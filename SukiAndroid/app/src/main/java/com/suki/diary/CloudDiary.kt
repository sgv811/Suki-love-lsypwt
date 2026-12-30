package com.suki.diary

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class DiaryTransfer(val date: LocalDate) {
    var percent by androidx.compose.runtime.mutableIntStateOf(0)
        internal set
}

class CloudDiary(private val app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("cloud-diary", 0)
    internal val timeline = DiaryTimeline(
        preferences,
        request = { path, method, body ->
            using(requireSession()) { MediaApi.timelineJson(it, path, method, body) }
        },
        upload = { clip, progress -> using(requireSession()) { MediaApi.upload(it, clip, progress) } },
        file = ::file,
    )
    internal val sharedBackgrounds = SharedBackgrounds(
        File(app.filesDir, "shared-backgrounds"),
        manifest = { owner, etag ->
            withBackgroundSession(owner) { connection, couple -> MediaApi.backgroundManifest(connection, couple, etag) }
        },
        download = { owner, target, revision ->
            withBackgroundSession(owner) { connection, couple ->
                MediaApi.backgroundImage(connection, couple, target.path, revision)
            }
        },
        save = { owner, target, revision, bytes ->
            withBackgroundSession(owner) { connection, couple ->
                MediaApi.saveBackground(connection, couple, target.path, revision, bytes)
            }
        },
    )
    internal val avatars = UserAvatars(
        File(app.filesDir, "avatars"),
        versions = { owner ->
            withAvatarSession(owner) { MediaApi.appJson(it, "/avatars?viewer=${owner.userId}") as JSONObject }
        },
        download = { owner, user, revision, thumbnail ->
            withAvatarSession(owner) { MediaApi.avatarImage(it, owner.userId, user, revision, thumbnail) }
        },
        upload = { owner, bytes ->
            withAvatarSession(owner) { MediaApi.saveAvatar(it, owner.userId, bytes) }
        },
    )
    var transfer by mutableStateOf<DiaryTransfer?>(null)
        private set
    private val uploads = Mutex()
    private val downloads = Mutex()
    private val timelineCovers = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    internal val albumImages = AlbumImageCache(File(app.cacheDir, "album-images"))
    internal var albumCacheScope by mutableStateOf<AlbumImageCache.Scope?>(null)
        private set
    private var session: AppSession? = null
    private var activeAccountKey: String? = null
    private var clipDirectory: File? = null
    private var remote = emptyMap<LocalDate, Day>()
    private var pending by mutableStateOf(emptyMap<LocalDate, Entry>())
    private var markers by mutableStateOf(emptyMap<LocalDate, Day>())
    private class MonthLoad {
        var completedAt: Long? = null
        var invalidated = false
    }
    private var monthLoads = mutableMapOf<YearMonth, MonthLoad>()
    private var dayLoads = mutableMapOf<LocalDate, Long?>()
    private val cacheWrites = mutableMapOf<String, Any>()
    var profile by mutableStateOf<AppProfile?>(null)
        private set
    var requiresLogin by mutableStateOf(false)
        private set
    var loginUsername by mutableStateOf("")
        private set
    var loginRequiredMessage by mutableStateOf("")
        private set
    var days by mutableStateOf(emptyMap<LocalDate, Day>())
        private set
    val calendarDays: Map<LocalDate, Day> by derivedStateOf {
        days + markers + pending.mapValues { (date, entry) ->
            (markers[date] ?: days[date] ?: Day()).put(Person.Me, entry)
        }
    }
    val bound: Boolean get() = profile?.coupleId != null
    val today: LocalDate get() = LocalDate.now(zone())

    fun select(address: String) {
        val normalized = normalizeMediaUrl(address)
        if (session?.address == normalized) return
        session = normalized?.let { AppSession(app, it) }
        session?.let {
            showProfile(it.cachedProfile)
            syncLoginState(it)
        } ?: run {
            requiresLogin = false
            loginUsername = ""
            loginRequiredMessage = ""
            showProfile(null)
        }
    }

    internal suspend fun savedLogins(): List<SavedLogin> {
        val selected = session ?: return emptyList()
        return selected.savedLogins().takeIf { session === selected }.orEmpty()
    }

    suspend fun login(username: String, password: String, rememberLogin: Boolean): Boolean {
        val selected = requireSession()
        val user = selected.login(username, password, rememberLogin)
        if (session !== selected) return false
        val cached = withContext(Dispatchers.IO) { readCachedDiary(storageKey("${selected.address}:${user.userId}")) }
        if (session !== selected) return false
        val currentUser = selected.cachedProfile?.takeIf { it.userId == user.userId } ?: return false
        requiresLogin = false
        loginUsername = username
        loginRequiredMessage = ""
        showProfile(currentUser, cached)
        return true
    }

    suspend fun register(username: String, password: String) =
        requireSession().register(username, password)

    suspend fun refreshProfile() {
        val selected = session ?: return
        if (!selected.isRemembered) return
        val user = AppProfile(request(selected, "/auth/me") as JSONObject)
        if (session === selected) updateProfile(selected, user)
    }

    suspend fun keepSessionFresh(): Long? {
        val selected = session ?: return null
        return try {
            val waitMillis = selected.keepAccessFresh()
            selected.cachedProfile?.let { updateProfile(selected, it) }
            waitMillis
        } catch (error: MediaRequestException) {
            if (session === selected && error.code in setOf("LOGIN_REQUIRED", "ACCOUNT_UNAVAILABLE")) {
                requiresLogin = true
                loginUsername = selected.savedUsername
                loginRequiredMessage = error.message.orEmpty().ifBlank { "请重新登录以恢复账号" }
                showProfile(null)
            }
            throw error
        }
    }

    suspend fun logout() {
        val selected = requireSession()
        showProfile(null)
        albumImages.prune()
        selected.logout()
        requiresLogin = false
        loginUsername = ""
        loginRequiredMessage = ""
    }

    suspend fun createInvite(code: String): String {
        val json = JSONObject().apply { if (code.isNotBlank()) put("code", code) }
        return (request(requireSession(), "/couple/invites", "POST", json) as JSONObject).getString("code")
    }

    suspend fun acceptInvite(code: String) {
        val selected = requireSession()
        val user = AppProfile(request(selected, "/couple/invites/accept", "POST", JSONObject().put("code", code)) as JSONObject)
        if (session === selected) updateProfile(selected, user)
    }

    internal suspend fun refreshDayIfStale(date: LocalDate) {
        val loads = dayLoads
        if (loads.containsKey(date)) {
            val last = loads[date] ?: return
            if (SystemClock.elapsedRealtime() - last < 12_000L) return
        }
        loads[date] = null
        try {
            refreshDay(date)
            loads[date] = SystemClock.elapsedRealtime()
        } finally {
            if (loads[date] == null) loads.remove(date)
        }
    }

    suspend fun refreshDay(date: LocalDate) {
        val selected = requireSession()
        val user = profile ?: return
        val previous = remote[date]
        val response = request(selected, "/sukilog/days/" + date) as JSONObject
        val record = withContext(Dispatchers.Default) {
            response.getJSONArray("entries").objects().fold(Day()) { day, item ->
                val person = if (item.getLong("userId") == user.userId) Person.Me else Person.Partner
                day.put(person, serverEntry(item, user.timeZone))
            }
        }
        if (session !== selected || profile?.userId != user.userId || profile?.coupleId != user.coupleId ||
            remote[date] != previous) return
        val updated = record.takeUnless { it == Day() }
        if (updated == previous) return
        remote = if (updated == null) remote - date else remote + (date to updated)
        refreshVisibleDays()
        invalidateMonth(date)
        val key = accountKey() ?: return
        writeDayCache("remote-", key, remote)
    }

    suspend fun refreshMonth(month: YearMonth) {
        val selected = requireSession()
        val user = profile ?: return
        val loads = monthLoads
        loads[month]?.let { ongoing ->
            val completedAt = ongoing.completedAt ?: return
            if (SystemClock.elapsedRealtime() - completedAt < MONTH_REFRESH_MILLIS) return
        }
        val load = MonthLoad()
        loads[month] = load
        try {
            val response = request(selected, "/sukilog/calendar?month=" + month) as JSONArray
            val current = withContext(Dispatchers.Default) {
                val records = linkedMapOf<LocalDate, Day>()
                response.objects().forEach { item ->
                    val date = LocalDate.parse(item.getString("date"))
                    val person = if (item.getLong("userId") == user.userId) Person.Me else Person.Partner
                    records[date] = (records[date] ?: Day()).put(person, Entry(Mood.valueOf(item.getString("mood")), "", "00:00", ""))
                }
                records
            }
            if (load.invalidated || loads !== monthLoads || session !== selected || profile?.userId != user.userId ||
                profile?.coupleId != user.coupleId) return
            val previous = markers.filterKeys { YearMonth.from(it) == month }
            if (previous != current) {
                markers = (markers - previous.keys) + current
                val key = accountKey() ?: return
                writeDayCache("markers-", key, markers)
            }
            load.completedAt = SystemClock.elapsedRealtime()
        } finally {
            if (load.completedAt == null) loads.remove(month)
        }
    }

    private fun invalidateMonth(date: LocalDate) {
        val month = YearMonth.from(date)
        val load = monthLoads[month] ?: return
        if (load.completedAt == null) load.invalidated = true
        else monthLoads.remove(month)
    }

    fun newClip(): File = (file(UUID.randomUUID().toString() + ".mp4") ?: throw IOException("请先登录"))
        .also { it.parentFile?.mkdirs() }

    fun file(name: String): File? {
        val directory = clipDirectory ?: return null
        if (!CLOUD_CLIP.matches(name)) return null
        return File(directory, name)
    }

    fun saveDraft(date: LocalDate, mood: Mood, note: String, clip: String?): Boolean {
        val key = accountKey() ?: return false
        val prior = days[date]?.me
        val name = clip ?: prior?.clip ?: return false
        if (!CLOUD_CLIP.matches(name)) return false
        val value = if (clip == null) {
            Entry(mood, note.trim(), prior?.time ?: "00:00", name, prior?.recordedAt)
        } else {
            val now = Instant.now()
            Entry(mood, note.trim(), now.atZone(zone()).format(TIME), name, now)
        }
        val updated = pending + (date to value)
        if (!preferences.edit().putString("pending-" + key, encodeDrafts(updated)).commit()) return false
        pending = updated
        refreshVisibleDays()
        return true
    }

    fun isPending(date: LocalDate): Boolean = pending.containsKey(date)

    suspend fun syncDrafts(): Int = pending.keys.count { syncDraft(it) }

    suspend fun syncDraft(date: LocalDate): Boolean = uploads.withLock {
        val selected = requireSession()
        val user = profile ?: return@withLock false
        val draft = pending[date] ?: return@withLock false
        val clip = file(draft.clip) ?: return@withLock false
        val active = DiaryTransfer(date)
        transfer = active
        try {
            // Editing existing cloud metadata does not require a copy of the video on this device.
            if (remote[date]?.me?.clip != draft.clip) {
                using(selected) { connection -> MediaApi.upload(connection, clip) { active.percent = it } }
            }
            active.percent = 100
            val body = JSONObject().put("mood", draft.mood.name).put("note", draft.note).put("mediaId", clip.nameWithoutExtension)
            val published = serverEntry(request(selected, "/sukilog/days/" + date + "/me", "PUT", body) as JSONObject, user.timeZone)
            if (session === selected && profile?.userId == user.userId && profile?.coupleId == user.coupleId) {
                val record = (remote[date] ?: Day()).put(Person.Me, published)
                val remoteChanged = record != remote[date]
                val draftSynced = pending[date] == draft
                if (!remoteChanged && !draftSynced) return@withLock false
                if (remoteChanged) remote = remote + (date to record)
                if (draftSynced) pending = pending - date
                refreshVisibleDays()
                invalidateMonth(date)
                val key = accountKey() ?: return@withLock false
                val edit = preferences.edit()
                if (remoteChanged) {
                    cacheWrites.remove("remote-" + key)
                    edit.putString("remote-" + key, encodeDays(remote))
                }
                if (draftSynced) edit.putString("pending-" + key, encodeDrafts(pending))
                edit.apply()
                return@withLock draftSynced
            }
            false
        } finally {
            transfer = null
        }
    }

    suspend fun getClip(name: String): File = downloads.withLock {
        val selected = requireSession()
        val destination = file(name) ?: throw IOException("没有可下载的视频")
        if (!withContext(Dispatchers.IO) { destination.isFile && destination.length() >= 16 }) {
            using(selected) { MediaApi.download(it, destination) }
        }
        destination
    }

    internal fun cachedTimelineCover(file: File): Bitmap? =
        timelineCovers.get(file.name).takeIf { session != null && albumCacheScope != null }

    internal suspend fun timelineCover(file: File, allowRemote: Boolean): Bitmap? {
        val selected = session ?: return null
        val owner = albumCacheScope ?: return null
        cachedTimelineCover(file)?.let { return it }
        val local = withContext(Dispatchers.IO) { if (file.isFile) orientedVideoFrame(file) else null }
        if (session !== selected || albumCacheScope !== owner) return null
        val cover = local ?: if (allowRemote) using(selected) { MediaApi.timelineCover(it, file) } else null
        if (session !== selected || albumCacheScope !== owner) return null
        if (cover != null) timelineCovers.put(file.name, cover)
        return cover
    }

    internal suspend fun timelineVideo(file: File): String {
        val path = "/media/videos/${file.nameWithoutExtension}/download-url"
        return (request(requireSession(), path) as JSONObject).getString("url")
    }

    suspend fun <T> withAlbumSession(action: suspend (MediaConnection) -> T): T =
        using(requireSession(), action)

    private suspend fun <T> withAvatarSession(owner: UserAvatars.Scope, action: suspend (MediaConnection) -> T): T {
        val selected = requireSession()
        return using(selected) {
            if (session !== selected || avatars.scope !== owner || selected.cachedProfile?.userId != owner.userId) {
                throw IOException("账号已切换")
            }
            action(it)
        }
    }

    private suspend fun <T> withBackgroundSession(owner: String, action: suspend (MediaConnection, Long) -> T): T {
        val selected = requireSession()
        val user = profile ?: throw IOException("请先登录")
        val couple = user.coupleId ?: throw IOException("请先绑定情侣空间")
        try {
            return using(selected) {
                val signedIn = selected.cachedProfile
                if (session !== selected || sharedBackgrounds.scope?.id != owner || signedIn == null ||
                    signedIn.userId != user.userId || signedIn.coupleId != user.coupleId
                ) throw IOException("情侣空间已切换")
                action(it, couple)
            }
        } catch (error: MediaRequestException) {
            if (session === selected && sharedBackgrounds.scope?.id == owner) {
                when (error.code) {
                    "COUPLE_REQUIRED" -> updateProfile(selected, user.copy(coupleId = null))
                    "BACKGROUND_COUPLE_CHANGED" -> refreshProfile()
                }
            }
            throw error
        }
    }

    private suspend fun request(selected: AppSession, path: String, method: String = "GET", data: JSONObject? = null) =
        using(selected) { MediaApi.appJson(it, path, method, data) }

    internal suspend fun loadPoints(before: String? = null): PointsPage {
        val selected = requireSession()
        val owner = accountKey() ?: throw IOException("请先登录")
        val path = before?.let { "/points?before=${Uri.encode(it)}" } ?: "/points"
        val json = request(selected, path) as JSONObject
        val page = withContext(Dispatchers.Default) {
            PointsPage(
                json.getLong("balance"),
                json.getJSONArray("items").objects().map {
                    PointsEntry(it.getString("id"), it.getString("kind"), it.getLong("delta"),
                        it.getString("reason"), Instant.parse(it.getString("createdAt")))
                }.toList(),
                json.optString("nextBefore").takeIf { !json.isNull("nextBefore") && it.isNotBlank() },
            )
        }
        if (session !== selected || accountKey() != owner) throw CancellationException("账号已切换")
        return page
    }

    private suspend fun <T> using(selected: AppSession, action: suspend (MediaConnection) -> T): T =
        try {
            selected.use(action)
        } catch (error: MediaRequestException) {
            if (session === selected && error.code in setOf("LOGIN_REQUIRED", "ACCOUNT_UNAVAILABLE")) {
                requiresLogin = true
                loginUsername = selected.savedUsername
                loginRequiredMessage = error.message.orEmpty().ifBlank { "请重新登录以恢复账号" }
                showProfile(null)
            }
            throw error
        }

    private suspend fun updateProfile(selected: AppSession, user: AppProfile) {
        val prior = profile
        selected.updateProfile(user)
        if (session !== selected || selected.cachedProfile?.userId != user.userId) return
        if (prior?.userId == user.userId && prior.coupleId == user.coupleId) profile = user
        else showProfile(user)
    }

    private fun requireSession() = session ?: throw IOException("请先填写后端地址")

    private fun syncLoginState(selected: AppSession) {
        if (session !== selected) return
        requiresLogin = selected.loginRequired
        loginUsername = selected.savedUsername
        loginRequiredMessage = if (requiresLogin) "请重新登录以恢复账号" else ""
    }

    private data class CachedDiary(
        val remote: Map<LocalDate, Day>,
        val pending: Map<LocalDate, Entry>,
        val markers: Map<LocalDate, Day>,
    )

    private fun readCachedDiary(key: String?) = CachedDiary(
        remote = read("remote-", key).mapValues { (_, value) -> Day(value.optJSONObject("me")?.entry(), value.optJSONObject("partner")?.entry()) },
        pending = read("pending-", key).mapValues { it.value.entry() },
        markers = read("markers-", key).mapValues { (_, value) -> Day(value.optJSONObject("me")?.entry(), value.optJSONObject("partner")?.entry()) },
    )

    private fun showProfile(user: AppProfile?, cached: CachedDiary? = null) {
        transfer = null
        profile = user
        monthLoads = mutableMapOf()
        dayLoads = mutableMapOf()
        timelineCovers.evictAll()
        val key = user?.let { storageKey(session?.address.orEmpty() + ":" + it.userId) }
        activeAccountKey = key
        clipDirectory = key?.let { File(app.filesDir, "cloud/$it") }
        val albumScope = user?.coupleId?.let { couple -> key?.let { storageKey("$it:$couple") } }
        timeline.bind(albumScope)
        sharedBackgrounds.bind(albumScope)
        avatars.bind(albumScope ?: key, user?.userId)
        val previousAlbumScope = albumCacheScope
        albumCacheScope = albumImages.activate(albumScope)
        if (previousAlbumScope != null && albumCacheScope !== previousAlbumScope) {
            viewModelScope.launch { albumImages.prune() }
        }
        val records = cached ?: readCachedDiary(key)
        remote = records.remote
        pending = records.pending
        markers = records.markers
        refreshVisibleDays()
    }

    private fun encodeDays(values: Map<LocalDate, Day>) = JSONObject().apply {
        values.forEach { (date, value) -> put(date.toString(), JSONObject().put("me", value.me?.json()).put("partner", value.partner?.json())) }
    }.toString()

    private fun writeDayCache(prefix: String, account: String, values: Map<LocalDate, Day>) {
        val key = prefix + account
        val version = Any()
        cacheWrites[key] = version
        viewModelScope.launch {
            val encoded = withContext(Dispatchers.Default) { encodeDays(values) }
            if (cacheWrites[key] === version) {
                preferences.edit().putString(key, encoded).apply()
                cacheWrites.remove(key)
            }
        }
    }

    private fun encodeDrafts(values: Map<LocalDate, Entry>) = JSONObject().apply {
        values.forEach { (date, value) -> put(date.toString(), value.json()) }
    }.toString()

    private fun refreshVisibleDays() {
        days = remote + pending.mapValues { (date, record) -> (remote[date] ?: Day()).put(Person.Me, record) }
    }

    private fun read(prefix: String, key: String?): Map<LocalDate, JSONObject> {
        if (key == null) return emptyMap()
        val data = runCatching { JSONObject(preferences.getString(prefix + key, "{}") ?: "{}") }.getOrNull() ?: return emptyMap()
        return data.keys().asSequence().associate { LocalDate.parse(it) to data.getJSONObject(it) }
    }

    private fun accountKey(): String? = activeAccountKey
    private fun zone(): ZoneId = profile?.timeZone?.let(ZoneId::of) ?: ZoneId.systemDefault()

    private fun serverEntry(value: JSONObject, timeZone: String): Entry {
        val recordedAt = Instant.parse(value.getString("updatedAt"))
        val clip = value.getString("mediaId") + ".mp4"
        if (!CLOUD_CLIP.matches(clip)) throw IOException("服务端视频 ID 无效")
        return Entry(
            Mood.valueOf(value.getString("mood")), value.optString("note"),
            recordedAt.atZone(ZoneId.of(timeZone)).format(TIME), clip, recordedAt,
        )
    }

    private fun JSONArray.objects() = (0 until length()).asSequence().map(::getJSONObject)
    private fun JSONObject.entry() = Entry(
        Mood.valueOf(getString("mood")), optString("note"), getString("time"), getString("clip"),
        optString("recordedAt").takeIf { it.isNotEmpty() }?.let(Instant::parse),
    )
    private fun Entry.json() = JSONObject().put("mood", mood.name).put("note", note).put("time", time).put("clip", clip)
        .put("recordedAt", recordedAt?.toString())

    private companion object {
        const val MONTH_REFRESH_MILLIS = 60_000L
        val CLOUD_CLIP = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.mp4")
        val TIME = DateTimeFormatter.ofPattern("HH:mm")
    }
}
