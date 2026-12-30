package com.suki.diary

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class TimelineMode(val label: String, val startHour: Int) {
    HOURLY("24 小时", 0), PERIODS("时间段", 6);

    fun startHours(): List<Int> = if (this == HOURLY) (0..23).toList()
        else PeriodStarts.map { (it + 6) % 24 }.sorted()

    fun slot(hour: Int, layoutVersion: Int): Int {
        val fromSix = (hour + 18) % 24
        if (this == HOURLY) return if (layoutVersion >= 2) hour else fromSix
        return PeriodStarts.indexOfLast { it <= fromSix } + if (layoutVersion >= 2) 24 else 0
    }
}

private val PeriodStarts = listOf(0, 3, 6, 8, 12, 16)
private val TimelineClock = DateTimeFormatter.ofPattern("HH:mm")
internal data class TimelineSlot(val index: Int, val label: String, val range: String)
internal data class CheckInStats(
    val date: LocalDate, val mine: Long, val partner: Long, val sharedDays: Long, val points: Long?,
    val mineToday: Boolean, val partnerToday: Boolean,
)
internal data class TimelineKey(val date: LocalDate, val slot: Int, val layoutVersion: Int = 2) {
    override fun toString() = "$date/$slot/$layoutVersion"
}
internal data class TimelineVideoTarget(val key: TimelineKey, val clip: String, val revision: Long) {
    fun json() = JSONObject().put("date", key.date).put("slot", key.slot).put("layoutVersion", key.layoutVersion)
        .put("clip", clip).put("revision", revision)

    companion object {
        fun read(value: JSONObject) = TimelineVideoTarget(
            TimelineKey(LocalDate.parse(value.getString("date")), value.getInt("slot"), value.getInt("layoutVersion")),
            value.getString("clip"), value.getLong("revision"),
        )
    }
}
internal data class TimelineVideoDeletion(val video: TimelineVideoTarget, val previous: TimelineVideoTarget?)
internal data class TimelineCapture(
    val scope: String, val key: TimelineKey, val time: Instant, val revision: Long,
) {
    fun json() = JSONObject().put("scope", scope).put("date", key.date).put("slot", key.slot)
        .put("time", time).put("revision", revision).put("layoutVersion", key.layoutVersion)

    companion object {
        fun read(json: JSONObject) = TimelineCapture(
            json.getString("scope"),
            TimelineKey(LocalDate.parse(json.getString("date")), json.getInt("slot"), json.optInt("layoutVersion", 1)),
            Instant.parse(json.getString("time")), json.getLong("revision"),
        )
    }
}

internal data class TimelineSettings(
    val zone: ZoneId, val mode: TimelineMode, val pending: TimelineMode?, val effectiveAt: Instant?, val layoutVersion: Int,
) {
    fun dateAt(instant: Instant): LocalDate = instant.atZone(zone).let {
        val start = if (layoutVersion >= 2) modeAt(instant).startHour else 6
        if (it.hour < start) it.toLocalDate().minusDays(1) else it.toLocalDate()
    }

    fun modeAt(instant: Instant): TimelineMode =
        if (pending != null && effectiveAt != null && !instant.isBefore(effectiveAt)) pending else mode

    fun keyAt(instant: Instant): TimelineKey {
        val date = dateAt(instant)
        return TimelineKey(date, modeAt(instant).slot(instant.atZone(zone).hour, layoutVersion), layoutVersion)
    }
}

internal data class TimelineRecord(
    val userId: Long, val slot: Int, val media: Entry, val revision: Long, val hasThumbnail: Boolean,
    val nickname: String = "",
)
internal data class TimelineDay(
    val date: LocalDate, val mode: TimelineMode, val slots: List<TimelineSlot>, val records: List<TimelineRecord>,
    val layoutVersion: Int,
)
internal data class TimelineDraft(val capture: TimelineCapture, val mood: Mood, val note: String, val clip: String) {
    fun json() = JSONObject().put("capture", capture.json()).put("mood", mood.name).put("note", note).put("clip", clip)
    fun publish() = JSONObject().put("capturedAt", capture.time).put("mood", mood.name).put("note", note)
        .put("mediaId", clip.removeSuffix(".mp4")).put("revision", capture.revision)
        .put("layoutVersion", capture.key.layoutVersion)

    fun preview(userId: Long, zone: ZoneId) = TimelineRecord(
        userId, capture.key.slot,
        Entry(mood, note, capture.time.atZone(zone).format(TimelineClock), clip, capture.time),
        revision = 0, hasThumbnail = false,
    )
}

internal class DiaryTimeline(
    private val preferences: SharedPreferences,
    private val request: suspend (String, String, JSONObject?) -> Any?,
    private val upload: suspend (File, (Int) -> Unit) -> Unit,
    private val file: (String) -> File?,
) {
    var scope by mutableStateOf<String?>(null)
        private set
    var settings by mutableStateOf<TimelineSettings?>(null)
        private set
    var checkIns by mutableStateOf<CheckInStats?>(null)
        private set
    var days by mutableStateOf(emptyMap<LocalDate, TimelineDay>())
        private set
    var markers by mutableStateOf(emptyMap<YearMonth, Set<LocalDate>>())
        private set
    var drafts by mutableStateOf(emptyMap<TimelineKey, TimelineDraft>())
        private set
    var transfer by mutableStateOf<DiaryTransfer?>(null)
        private set
    var conflicts by mutableStateOf(emptySet<TimelineKey>())
        private set

    private val settingsLock = Mutex()
    private val checkInsLock = Mutex()
    private val publishing = Mutex()
    private val saving = Mutex()
    private val monthLoadedAt = mutableMapOf<YearMonth, Long>()
    private val loadingMonths = mutableMapOf<YearMonth, Any>()
    private var cachedDays = mutableSetOf<LocalDate>()
    private var dayLoads = mutableMapOf<LocalDate, Long?>()
    private val dayReads = mutableMapOf<LocalDate, Any>()
    private var settingsLoadedAt: Long? = null
    private var serverClock: Pair<Instant, Long>? = null

    fun now(): Instant = serverClock?.let { (instant, receivedAt) ->
        instant.plusMillis(SystemClock.elapsedRealtime() - receivedAt)
    } ?: Instant.now()

    fun bind(next: String?) {
        if (next == scope) return
        scope = next
        serverClock = null
        settings = next?.let { runCatching { read("timeline-mode-$it")?.let(::parseSettings) }.getOrNull() }
        checkIns = next?.let { runCatching { read("timeline-check-ins-$it")?.let(::parseCheckIns) }.getOrNull() }
        days = emptyMap()
        markers = emptyMap()
        monthLoadedAt.clear()
        loadingMonths.clear()
        cachedDays = mutableSetOf()
        dayLoads = mutableMapOf()
        dayReads.clear()
        settingsLoadedAt = null
        conflicts = emptySet()
        transfer = null
        val stored = next?.let { read("timeline-drafts-$it") }
        drafts = stored?.let { data ->
            data.keys().asSequence().mapNotNull { key ->
                runCatching {
                    val row = data.getJSONObject(key)
                    val capture = TimelineCapture.read(row.getJSONObject("capture"))
                    if (capture.scope != next) return@runCatching null
                    capture.key to TimelineDraft(capture, Mood.valueOf(row.getString("mood")), row.getString("note"), row.getString("clip"))
                }.getOrNull()
            }.toMap()
        }.orEmpty()
    }

    suspend fun refreshSettings(mode: TimelineMode? = null, ifStale: Boolean = false) = settingsLock.withLock {
        val owner = scope ?: return@withLock
        if (mode == null && ifStale && settingsLoadedAt?.let { SystemClock.elapsedRealtime() - it < 12_000L } == true) {
            return@withLock
        }
        val body = mode?.let { JSONObject().put("mode", it.name) }
        val response = request("/timeline", if (body == null) "GET" else "PUT", body) as JSONObject
        if (owner == scope) {
            serverClock = Instant.parse(response.getString("serverTime")) to SystemClock.elapsedRealtime()
            settings = parseSettings(response)
            settingsLoadedAt = SystemClock.elapsedRealtime()
            preferences.edit().putString("timeline-mode-$owner", response.toString()).apply()
        }
    }

    suspend fun loadCachedDay(date: LocalDate) {
        val owner = scope ?: return
        val checked = cachedDays
        if (days[date] != null || date in checked) return
        val cacheKey = "timeline-day-civil-$owner-$date"
        val cached = withContext(Dispatchers.IO) { runCatching { read(cacheKey)?.let(::parseDay) }.getOrNull() }
        if (checked !== cachedDays) return
        checked.add(date)
        if (cached != null && days[date] == null) days = days + (date to cached)
    }

    suspend fun refreshDayIfStale(date: LocalDate) {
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
        val owner = scope ?: return
        val loads = dayLoads
        loadCachedDay(date)
        if (loads !== dayLoads) return
        val read = Any()
        dayReads[date] = read
        try {
            val response = request("/days/$date", "GET", null) as JSONObject
            val fresh = withContext(Dispatchers.Default) { parseDay(response) }
            if (dayReads[date] === read) {
                storeDay(owner, fresh, response)
            }
        } finally {
            if (dayReads[date] === read) dayReads.remove(date)
        }
    }

    private fun storeDay(owner: String, fresh: TimelineDay, response: JSONObject) {
        if (days[fresh.date] != fresh) days = days + (fresh.date to fresh)
        preferences.edit().putString("timeline-day-civil-$owner-${fresh.date}", response.toString()).apply()
    }

    suspend fun refreshMonth(month: YearMonth, force: Boolean = false) {
        val owner = scope ?: return
        val last = monthLoadedAt[month]
        if (!force && (month in loadingMonths || last != null && SystemClock.elapsedRealtime() - last < 60_000L)) return
        val read = Any()
        loadingMonths[month] = read
        try {
            val response = request("/calendar?month=$month", "GET", null) as JSONArray
            if (owner == scope && loadingMonths[month] === read) {
                markers = markers + (month to response.rows().map { LocalDate.parse(it.getString("date")) }.toSet())
                monthLoadedAt[month] = SystemClock.elapsedRealtime()
            }
        } finally {
            if (loadingMonths[month] === read) loadingMonths.remove(month)
        }
    }

    fun displayedDraftKey(key: TimelineKey): TimelineKey {
        val draft = drafts[key] ?: return key
        val day = days[key.date] ?: return key
        if (key.layoutVersion != 1 || day.layoutVersion < 2) return key
        return if (day.mode == TimelineMode.HOURLY) {
            val time = draft.capture.time.atZone(settings?.zone ?: ZoneId.systemDefault())
            TimelineKey(time.toLocalDate(), time.hour)
        } else {
            TimelineKey(key.date, key.slot + 24)
        }
    }

    fun videoEntriesForExport(date: LocalDate, userId: Long): List<Entry> {
        val local = drafts.values.mapNotNull { draft ->
            val key = displayedDraftKey(draft.capture.key)
            if (key.date == date) key.slot to draft else null
        }.sortedBy { (_, draft) -> draft.capture.time }.toMap()
        val published = days[date]?.records.orEmpty()
            .filterNot { it.userId == userId && it.slot in local }
            .map { it.media }
        return published + local.values.map { draft ->
            draft.preview(userId, settings?.zone ?: ZoneId.systemDefault()).media
        }
    }

    suspend fun refreshCheckIns() {
        val owner = scope ?: return
        checkInsLock.withLock {
            if (owner != scope) return@withLock
            val json = request("/check-ins", "GET", null) as JSONObject
            val fresh = parseCheckIns(json)
            if (owner == scope && checkIns != fresh) {
                checkIns = fresh
                preferences.edit().putString("timeline-check-ins-$owner", json.toString()).apply()
            }
        }
    }

    suspend fun refreshDraftTarget(key: TimelineKey) {
        refreshDay(key.date)
        val displayed = displayedDraftKey(key)
        if (displayed.date != key.date) refreshDay(displayed.date)
    }

    fun mine(key: TimelineKey, userId: Long): TimelineRecord? {
        val displayed = displayedDraftKey(key)
        return days[displayed.date]?.records?.firstOrNull { it.slot == displayed.slot && it.userId == userId }
    }

    fun capture(expected: TimelineKey, userId: Long, expectedRevision: Long): TimelineCapture {
        val owner = scope ?: throw IOException("请先绑定情侣空间")
        val now = now().truncatedTo(ChronoUnit.MILLIS)
        val current = settings?.keyAt(now) ?: throw IOException("正在同步拍摄时间线")
        if (current != expected) throw IOException("拍摄节点已切换，请返回日记选择当前节点")
        if (days[current.date] == null) throw IOException("请先加载当天的记录")
        val revision = mine(current, userId)?.revision ?: 0L
        if (revision != expectedRevision) throw IOException("这个节点已有更新，请返回日记重新确认")
        return TimelineCapture(owner, current, now, revision)
    }

    suspend fun save(capture: TimelineCapture, mood: Mood, note: String, clip: String): Boolean = saving.withLock {
        if (capture.scope != scope) return@withLock false
        val draft = TimelineDraft(capture, mood, note.trim(), clip)
        persist(capture.scope, drafts + (capture.key to draft))
    }

    private fun pendingVideo(target: TimelineVideoTarget) =
        drafts.entries.firstOrNull { (key, draft) -> draft.clip == target.clip && displayedDraftKey(key) == target.key }

    fun video(target: TimelineVideoTarget, userId: Long): Entry? =
        pendingVideo(target)?.value?.let { draft ->
            draft.preview(userId, settings?.zone ?: ZoneId.systemDefault()).media
        } ?: mine(target.key, userId)?.media?.takeIf { it.clip == target.clip }

    private fun publishedVideo(target: TimelineVideoTarget, userId: Long): TimelineRecord {
        return mine(target.key, userId)?.takeIf {
            it.media.clip == target.clip && (target.revision == 0L || it.revision == target.revision)
        } ?: throw MediaRequestException("此节点已更新，请刷新后重试", 409, "TIMELINE_VERSION_CONFLICT")
    }

    suspend fun editVideo(target: TimelineVideoTarget, userId: Long, mood: Mood, note: String): Boolean = publishing.withLock {
        val owner = scope ?: return@withLock false
        val editedDraft = saving.withLock {
            pendingVideo(target)?.let { (key, draft) ->
                persist(owner, drafts + (key to draft.copy(mood = mood, note = note.trim())))
            }
        }
        if (editedDraft != null) return@withLock editedDraft
        val record = publishedVideo(target, userId)
        val body = JSONObject().put("mood", mood.name).put("note", note.trim())
            .put("mediaId", record.media.clip.removeSuffix(".mp4")).put("revision", record.revision)
        val response = request("${videoPath(target.key)}/mood", "PUT", body) as JSONObject
        acceptVideoUpdate(owner, target.key.date, response)
    }

    suspend fun deleteVideo(deletion: TimelineVideoDeletion, userId: Long): Boolean = publishing.withLock {
        val owner = scope ?: return@withLock false
        val target = deletion.video
        val draft = pendingVideo(target)
        val published = mine(target.key, userId)
        if (draft == null || published != null) {
            val publishedTarget = if (draft != null && published?.media?.clip != target.clip) {
                deletion.previous ?: throw MediaRequestException("此节点已更新，请刷新后重试", 409, "TIMELINE_VERSION_CONFLICT")
            } else target
            val record = publishedVideo(publishedTarget, userId)
            val query = "mediaId=${record.media.clip.removeSuffix(".mp4")}&revision=${record.revision}"
            val response = try {
                request("${videoPath(target.key)}?$query", "DELETE", null) as JSONObject
            } catch (failure: MediaRequestException) {
                if (failure.status == 405) {
                    throw MediaRequestException("当前后端版本不支持删除已发布的视频，请更新后端", failure.status, failure.code)
                }
                throw failure
            }
            if (!acceptVideoUpdate(owner, target.key.date, response)) return@withLock false
            val month = YearMonth.from(target.key.date)
            monthLoadedAt.remove(month)
            loadingMonths.remove(month)
        }
        if (draft == null) return@withLock true
        saving.withLock removeDraft@{
            if (owner != scope || drafts[draft.key] != draft.value) return@removeDraft false
            val removed = persist(owner, drafts - draft.key)
            if (removed) conflicts = conflicts - draft.key
            removed
        }
    }

    private fun videoPath(key: TimelineKey) = "/days/${key.date}/slots/${key.slot}/me"

    private fun acceptVideoUpdate(owner: String, date: LocalDate, response: JSONObject): Boolean {
        if (owner != scope) return false
        dayReads.remove(date)
        storeDay(owner, parseDay(response), response)
        return true
    }

    suspend fun sync(key: TimelineKey, userId: Long, replaceRevision: Long? = null): Boolean = publishing.withLock publish@{
        val owner = scope ?: return@publish false
        var draft = drafts[key] ?: return@publish false
        if (replaceRevision != null) {
            draft = saving.withLock rebase@{
                val pending = drafts[key]?.takeIf { it == draft && owner == scope } ?: return@rebase null
                val rebased = pending.copy(capture = pending.capture.copy(revision = replaceRevision))
                if (!persist(owner, drafts + (key to rebased))) throw IOException("无法保存草稿")
                rebased
            } ?: return@publish false
        } else if (key in conflicts) {
            return@publish false
        }

        if (owner != scope) return@publish false
        val status = DiaryTransfer(key.date)
        transfer = status
        try {
            val clip = file(draft.clip) ?: throw IOException("本机原片不存在")
            if (mine(key, userId)?.media?.clip != draft.clip) upload(clip) { status.percent = it }
            if (owner != scope) return@publish false
            status.percent = 100
            val response = request("/days/${key.date}/slots/${key.slot}/me", "PUT", draft.publish()) as JSONObject
            if (owner != scope) return@publish false
            val saved = parseRecord(response, settings?.zone ?: ZoneId.systemDefault())
            val savedDate = response.optString("date").takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: key.date
            val savedLayout = if (response.has("date")) 2 else 1
            dayReads.remove(savedDate)
            days[savedDate]?.takeIf { it.layoutVersion == savedLayout }?.let { present ->
                val rows = present.records.filterNot { it.slot == saved.slot && it.userId == saved.userId } + saved
                days = days + (savedDate to present.copy(records = rows))
            }
            val month = YearMonth.from(savedDate)
            monthLoadedAt.remove(month)
            loadingMonths.remove(month)
            markers = markers + (month to (markers[month].orEmpty() + savedDate))
            conflicts = conflicts - key
            saving.withLock {
                if (owner != scope || drafts[key] != draft) false
                else persist(owner, drafts - key)
            }
        } catch (error: MediaRequestException) {
            if (owner == scope && error.code == "TIMELINE_VERSION_CONFLICT") conflicts = conflicts + key
            throw error
        } finally {
            if (transfer === status) transfer = null
        }
    }

    private suspend fun persist(owner: String, next: Map<TimelineKey, TimelineDraft>): Boolean {
        val json = JSONObject().apply { next.forEach { (key, draft) -> put(key.toString(), draft.json()) } }
        val written = withContext(Dispatchers.IO) { preferences.edit().putString("timeline-drafts-$owner", json.toString()).commit() }
        if (written && owner == scope) drafts = next
        return written && owner == scope
    }

    private fun read(key: String): JSONObject? =
        runCatching { JSONObject(preferences.getString(key, null) ?: return null) }.getOrNull()

    private fun parseCheckIns(json: JSONObject) = CheckInStats(
        LocalDate.parse(json.getString("date")), json.getLong("mine"), json.getLong("partner"),
        json.getLong("sharedDays"), if (json.isNull("pointsBalance")) null else json.getLong("pointsBalance"),
        json.getBoolean("mineToday"), json.getBoolean("partnerToday"),
    )

    private fun parseSettings(json: JSONObject): TimelineSettings {
        val pending = json.optJSONObject("pending")
        return TimelineSettings(
            ZoneId.of(json.getString("timeZone")), TimelineMode.valueOf(json.getString("mode")),
            pending?.getString("mode")?.let(TimelineMode::valueOf),
            pending?.optString("effectiveAt")?.takeIf { it.isNotBlank() }?.let(Instant::parse),
            json.optInt("layoutVersion", 1),
        )
    }

    private fun parseDay(json: JSONObject): TimelineDay {
        val zone = ZoneId.of(json.getString("timeZone"))
        return TimelineDay(
            LocalDate.parse(json.getString("date")), TimelineMode.valueOf(json.getString("mode")),
            json.getJSONArray("slots").rows().map { TimelineSlot(it.getInt("index"), it.getString("label"), it.getString("range")) },
            json.getJSONArray("entries").rows().map { parseRecord(it, zone) },
            json.optInt("layoutVersion", 1),
        )
    }

    private fun parseRecord(json: JSONObject, zone: ZoneId): TimelineRecord {
        val capturedAt = Instant.parse(json.getString("capturedAt"))
        return TimelineRecord(
            json.getString("userId").toLong(), json.getInt("slot"),
            Entry(
                Mood.valueOf(json.getString("mood")), json.optString("note"),
                capturedAt.atZone(zone).format(TimelineClock), json.getString("mediaId") + ".mp4", capturedAt,
            ),
            json.getLong("revision"), json.getBoolean("hasThumbnail"),
            json.optString("nickname", ""),
        )
    }

    private fun JSONArray.rows() = (0 until length()).map(::getJSONObject)
}
