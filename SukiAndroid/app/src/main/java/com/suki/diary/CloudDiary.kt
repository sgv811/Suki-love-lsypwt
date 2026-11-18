package com.suki.diary

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class CloudDiary(private val app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("cloud-diary", 0)
    private val uploads = Mutex()
    private val downloads = Mutex()
    private var session: AppSession? = null
    private var remote = emptyMap<LocalDate, Day>()
    private var pending = emptyMap<LocalDate, Entry>()
    private var markers by mutableStateOf(emptyMap<LocalDate, Day>())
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
    val calendarDays: Map<LocalDate, Day>
        get() = days + markers + pending.mapValues { (date, entry) ->
            (markers[date] ?: days[date] ?: Day()).put(Person.Me, entry)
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

    suspend fun login(username: String, password: String) {
        val selected = requireSession()
        val user = selected.login(username, password)
        if (session === selected) {
            requiresLogin = false
            loginUsername = username
            loginRequiredMessage = ""
            showProfile(user)
        }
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

    suspend fun refreshDay(date: LocalDate) {
        val selected = requireSession()
        val user = profile ?: return
        val previous = remote[date]
        val response = request(selected, "/sukilog/days/" + date) as JSONObject
        var record = Day()
        response.getJSONArray("entries").objects().forEach { item ->
            val person = if (item.getLong("userId") == user.userId) Person.Me else Person.Partner
            record = record.put(person, serverEntry(item, user.timeZone))
        }
        if (session !== selected || profile?.userId != user.userId || remote[date] != previous) return
        remote = remote + (date to record)
        publish()
    }

    suspend fun refreshMonth(month: YearMonth) {
        val selected = requireSession()
        val user = profile ?: return
        val response = request(selected, "/sukilog/calendar?month=" + month) as JSONArray
        val current = linkedMapOf<LocalDate, Day>()
        response.objects().forEach { item ->
            val date = LocalDate.parse(item.getString("date"))
            val person = if (item.getLong("userId") == user.userId) Person.Me else Person.Partner
            current[date] = (current[date] ?: Day()).put(person, Entry(Mood.valueOf(item.getString("mood")), "", "00:00", ""))
        }
        if (session !== selected || profile?.userId != user.userId) return
        markers = markers.filterKeys { YearMonth.from(it) != month } + current
        publish()
    }

    fun newClip(): File = file(UUID.randomUUID().toString() + ".mp4") ?: throw IOException("请先登录")

    fun file(name: String): File? {
        val key = accountKey() ?: return null
        if (!CLOUD_CLIP.matches(name)) return null
        return File(File(app.filesDir, "cloud/" + key).apply { mkdirs() }, name)
    }

    fun saveDraft(date: LocalDate, mood: Mood, note: String, clip: String?): Boolean {
        val key = accountKey() ?: return false
        val prior = days[date]?.me
        val name = clip ?: prior?.clip ?: return false
        if (!CLOUD_CLIP.matches(name)) return false
        val value = Entry(mood, note.trim(), if (clip == null) prior?.time ?: "00:00" else LocalTime.now(zone()).format(TIME), name)
        val updated = pending + (date to value)
        val encoded = JSONObject()
        updated.forEach { (date, entry) -> encoded.put(date.toString(), entry.json()) }
        if (!preferences.edit().putString("pending-" + key, encoded.toString()).commit()) return false
        pending = updated
        publish()
        return true
    }

    fun isPending(date: LocalDate): Boolean = pending.containsKey(date)

    fun canExport(date: LocalDate): Boolean = remote[date]?.let { it.me != null && it.partner != null } == true && !isPending(date)

    suspend fun syncDrafts() {
        for (date in pending.keys) syncDraft(date)
    }

    suspend fun syncDraft(date: LocalDate) = uploads.withLock {
        val selected = requireSession()
        val user = profile ?: return@withLock
        val draft = pending[date] ?: return@withLock
        val clip = file(draft.clip) ?: return@withLock
        // Editing existing cloud metadata does not require a copy of the video on this device.
        if (remote[date]?.me?.clip != draft.clip) {
            using(selected) { MediaApi.upload(it, clip) }
        }
        val body = JSONObject().put("mood", draft.mood.name).put("note", draft.note).put("mediaId", clip.nameWithoutExtension)
        val published = serverEntry(request(selected, "/sukilog/days/" + date + "/me", "PUT", body) as JSONObject, user.timeZone)
        if (session === selected && profile?.userId == user.userId) {
            remote = remote + (date to (remote[date] ?: Day()).put(Person.Me, published))
            if (pending[date] == draft) pending = pending - date
            publish()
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

    private suspend fun request(selected: AppSession, path: String, method: String = "GET", data: JSONObject? = null) =
        using(selected) { MediaApi.appJson(it, path, method, data) }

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

    private fun showProfile(user: AppProfile?) {
        profile = user
        val key = accountKey()
        remote = read("remote-", key).mapValues { (_, value) -> Day(value.optJSONObject("me")?.entry(), value.optJSONObject("partner")?.entry()) }
        pending = read("pending-", key).mapValues { it.value.entry() }
        markers = read("markers-", key).mapValues { (_, value) -> Day(value.optJSONObject("me")?.entry(), value.optJSONObject("partner")?.entry()) }
        refreshVisibleDays()
    }

    private fun publish() {
        refreshVisibleDays()
        val key = accountKey() ?: return
        fun encode(values: Map<LocalDate, Day>) = JSONObject().apply {
            values.forEach { (date, value) -> put(date.toString(), JSONObject().put("me", value.me?.json()).put("partner", value.partner?.json())) }
        }
        val draft = JSONObject().apply { pending.forEach { (date, value) -> put(date.toString(), value.json()) } }
        preferences.edit().putString("remote-" + key, encode(remote).toString())
            .putString("pending-" + key, draft.toString()).putString("markers-" + key, encode(markers).toString()).apply()
    }

    private fun refreshVisibleDays() {
        days = remote + pending.mapValues { (date, record) -> (remote[date] ?: Day()).put(Person.Me, record) }
    }

    private fun read(prefix: String, key: String?): Map<LocalDate, JSONObject> {
        if (key == null) return emptyMap()
        val data = runCatching { JSONObject(preferences.getString(prefix + key, "{}") ?: "{}") }.getOrNull() ?: return emptyMap()
        return data.keys().asSequence().associate { LocalDate.parse(it) to data.getJSONObject(it) }
    }

    private fun accountKey(): String? = profile?.let { storageKey(session?.address.orEmpty() + ":" + it.userId) }
    private fun zone(): ZoneId = profile?.timeZone?.let(ZoneId::of) ?: ZoneId.systemDefault()

    private fun serverEntry(value: JSONObject, timeZone: String): Entry = Entry(
        Mood.valueOf(value.getString("mood")), value.optString("note"),
        Instant.parse(value.getString("updatedAt")).atZone(ZoneId.of(timeZone)).format(TIME),
        if (CLOUD_CLIP.matches(value.getString("mediaId") + ".mp4")) value.getString("mediaId") + ".mp4"
        else throw IOException("服务端视频 ID 无效"),
    )

    private fun JSONArray.objects() = (0 until length()).asSequence().map(::getJSONObject)
    private fun JSONObject.entry() = Entry(Mood.valueOf(getString("mood")), optString("note"), getString("time"), getString("clip"))
    private fun Entry.json() = JSONObject().put("mood", mood.name).put("note", note).put("time", time).put("clip", clip)

    private companion object {
        val CLOUD_CLIP = Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.mp4")
        val TIME = DateTimeFormatter.ofPattern("HH:mm")
    }
}
