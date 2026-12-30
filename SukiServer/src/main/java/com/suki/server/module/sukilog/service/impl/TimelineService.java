package com.suki.server.module.sukilog.service.impl;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.common.util.Validators;
import com.suki.server.module.points.service.impl.PointsService;
import com.suki.server.module.sukilog.domain.Mood;
import com.suki.server.module.sukilog.mapper.CheckInStatsStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TimelineService
{
    private static final int PERIOD_START_HOUR = 6;
    private static final int[] PERIOD_STARTS = {0, 3, 6, 8, 12, 16};
    private static final String[] PERIOD_LABELS = {"早晨", "上午", "中午", "下午", "晚上", "深夜"};
    private static final String ENTRY_SELECT = """
            SELECT d.slot_index,d.mode,d.user_id,u.nickname,d.mood,d.note,d.media_id,d.revision,d.captured_at,
                   m.status, m.thumbnail_key IS NOT NULL AS has_thumbnail
            FROM suki_log_timeline_entry d
            JOIN suki_user u ON u.user_id=d.user_id
            JOIN suki_media m ON m.media_id=d.media_id
            WHERE d.couple_id=? AND d.log_date=?
            """;

    private final JdbcTemplate jdbc;
    private final CheckInStatsStore checkInStats;
    private final PointsService points;

    public record CheckIns(LocalDate date, long mine, long partner, long sharedDays, long points,
                           boolean mineToday, boolean partnerToday)
    {
        // Identify balances backed by the ledger without breaking older clients that read points.
        @JsonProperty("pointsBalance")
        public long pointsBalance() { return points; }
    }

    @Transactional(readOnly = true)
    public CheckIns checkIns(long coupleId, long userId)
    {
        var stats = checkInStats.snapshot(coupleId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COUPLE_NOT_FOUND", "情侣空间不存在"));
        ZoneId zone = stats.zone();
        LocalDate today = LocalDate.now(zone);
        LocalDateTime start = LocalDateTime.ofInstant(today.atStartOfDay(zone).toInstant(), ZoneOffset.UTC);
        LocalDateTime end = LocalDateTime.ofInstant(today.plusDays(1).atStartOfDay(zone).toInstant(), ZoneOffset.UTC);
        // A period-mode clip captured before 06:00 can belong to yesterday's log.
        var authors = jdbc.queryForList("""
                SELECT user_id FROM suki_log_timeline_entry
                WHERE couple_id=? AND log_date BETWEEN ? AND ? AND captured_at>=? AND captured_at<?
                UNION SELECT user_id FROM suki_log_entry WHERE couple_id=? AND log_date=?
                """, Long.class, coupleId, today.minusDays(1), today, start, end, coupleId, today);
        return new CheckIns(today, stats.mine(), stats.partner(), stats.sharedDays(), stats.points(),
                authors.contains(userId), authors.stream().anyMatch(id -> id != userId));
    }

    @Transactional(readOnly = true)
    public Timeline settings(long coupleId)
    {
        return settings(coupleId, zone(coupleId, false), Instant.now());
    }

    @Transactional
    public Timeline schedule(long coupleId, long userId, Mode requested)
    {
        if (requested == null) throw invalid("请选择拍摄时间线");
        ZoneId zone = zone(coupleId, true);
        Instant now = Instant.now();
        Timeline current = settings(coupleId, zone, now);
        LocalDate effective = current.pending() == null ? now.atZone(zone).toLocalDate().plusDays(1)
                : current.pending().effectiveDate();
        if (requested == current.mode())
        {
            jdbc.update("DELETE FROM suki_log_timeline_mode WHERE couple_id=? AND effective_log_date=?",
                    coupleId, effective);
        }
        else
        {
            jdbc.update("""
                    INSERT INTO suki_log_timeline_mode (couple_id,effective_log_date,mode,changed_by,updated_at)
                    VALUES (?,?,?,?,UTC_TIMESTAMP(3))
                    ON DUPLICATE KEY UPDATE mode=VALUES(mode),changed_by=VALUES(changed_by),updated_at=VALUES(updated_at)
                    """, coupleId, effective, requested.name(), userId);
        }
        return settings(coupleId, zone, now);
    }

    @Transactional(readOnly = true)
    public Day day(long coupleId, LocalDate date)
    {
        ZoneId zone = zone(coupleId, false);
        Mode mode = modeAt(coupleId, date);
        List<Entry> entries = jdbc.query(ENTRY_SELECT + " ORDER BY d.slot_index,d.user_id",
                (row, index) -> entry(date, row), coupleId, date);
        List<Slot> visible = new ArrayList<>(slots(mode));
        Mode other = mode == Mode.HOURLY ? Mode.PERIODS : Mode.HOURLY;
        boolean switchMorning = mode == Mode.PERIODS && modeAt(coupleId, date.minusDays(1)) == Mode.HOURLY;
        slots(other).stream().filter(slot -> (switchMorning && slot.startHour() < PERIOD_START_HOUR)
                || entries.stream().anyMatch(entry -> entry.slot() == slot.index())).forEach(visible::add);
        int lateNight = publicSlot(Mode.PERIODS, PERIOD_STARTS.length - 1);
        if (mode == Mode.PERIODS && modeAt(coupleId, date.plusDays(1)) == Mode.HOURLY
                && entries.stream().noneMatch(entry -> entry.slot() == lateNight
                    && entry.capturedAt().atZone(zone).toLocalDate().isAfter(date)))
        {
            visible.replaceAll(slot -> slot.index() == lateNight
                    ? new Slot(slot.index(), slot.label(), "22:00–23:59", slot.mode(), slot.startHour()) : slot);
        }
        visible.sort(Comparator.comparingInt(Slot::startHour).thenComparingInt(Slot::index));
        return new Day(date, zone.getId(), mode, visible, entries, 2);
    }

    public List<Marker> calendar(long coupleId, YearMonth month)
    {
        return jdbc.query("""
                SELECT log_date, SUM(total) AS total FROM (
                  SELECT log_date, COUNT(*) AS total FROM suki_log_timeline_entry
                  WHERE couple_id=? AND log_date BETWEEN ? AND ? GROUP BY log_date
                  UNION ALL
                  SELECT log_date, COUNT(*) AS total FROM suki_log_entry
                  WHERE couple_id=? AND log_date BETWEEN ? AND ? GROUP BY log_date
                ) AS days GROUP BY log_date ORDER BY log_date
                """, (row, index) -> new Marker(row.getObject("log_date", LocalDate.class), row.getInt("total")),
                coupleId, month.atDay(1), month.atEndOfMonth(), coupleId, month.atDay(1), month.atEndOfMonth());
    }

    @Transactional
    public Entry publish(long coupleId, long userId, LocalDate date, int slot, Save request)
    {
        if (request.mood() == null || request.capturedAt() == null || request.revision() < 0)
            throw invalid("日记节点数据不完整");
        String note = request.note() == null ? "" : request.note();
        if (note.codePointCount(0, note.length()) > 500) throw invalid("日记文字不能超过 500 字");
        Validators.videoId(request.mediaId());

        ZoneId zone = zone(coupleId, true);
        Instant capturedAt = request.capturedAt().truncatedTo(ChronoUnit.MILLIS);
        Instant now = Instant.now();
        // Check the bounds before converting a client-supplied instant to local time.
        if (capturedAt.isAfter(now) || capturedAt.isBefore(Instant.parse("1000-01-02T00:00:00Z")))
            throw invalid("拍摄时间无效，请检查手机时间");
        Node target = publicationNode(coupleId, date, slot, capturedAt, zone, request.layoutVersion());
        LocalDate logDay = target.date();
        Mode mode = target.mode();
        int storedSlot = target.slot();
        var media = jdbc.query("""
                SELECT status FROM suki_media WHERE media_id=? AND couple_id=? AND owner_id=?
                """, (row, index) -> row.getInt(1), request.mediaId(), coupleId, userId);
        if (media.isEmpty())
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.MEDIA_NOT_FOUND, "没有找到自己的视频");
        if (media.get(0) != 1)
            throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.UPLOAD_NOT_READY, "视频尚未确认上传");

        Entry current = find(coupleId, userId, target);
        if (current != null && current.mediaId().equals(request.mediaId()) && current.mood() == request.mood()
                && current.note().equals(note) && current.capturedAt().equals(capturedAt))
            return current;
        long revision = current == null ? 0 : current.revision();
        if (revision != request.revision())
            throw new ApiException(HttpStatus.CONFLICT, "TIMELINE_VERSION_CONFLICT", "此节点已更新，请刷新后确认是否替换");

        LocalDateTime captureUtc = LocalDateTime.ofInstant(capturedAt, ZoneOffset.UTC);
        if (current == null)
        {
            jdbc.update("""
                    INSERT INTO suki_log_timeline_entry
                      (couple_id,log_date,slot_index,user_id,mode,captured_at,mood,note,media_id,revision,updated_at,layout_version)
                    VALUES (?,?,?,?,?,?,?,?,?,1,UTC_TIMESTAMP(3),2)
                    """, coupleId, logDay, storedSlot, userId, mode.name(), captureUtc, request.mood().name(), note, request.mediaId());
            checkInStats.recordAdded(coupleId, userId, logDay);
            points.addCheckIn(userId, pointKey(coupleId, target), pointReason(target));
        }
        else
        {
            jdbc.update("""
                    UPDATE suki_log_timeline_entry
                    SET captured_at=?,mood=?,note=?,media_id=?,revision=revision+1,updated_at=UTC_TIMESTAMP(3)
                    WHERE couple_id=? AND log_date=? AND slot_index=? AND user_id=? AND mode=?
                    """, captureUtc, request.mood().name(), note, request.mediaId(), coupleId, logDay, storedSlot, userId, mode.name());
        }
        return find(coupleId, userId, target);
    }

    private Entry find(long coupleId, long userId, Node node)
    {
        return jdbc.query(ENTRY_SELECT + " AND d.slot_index=? AND d.user_id=? AND d.mode=?",
                (row, index) -> entry(node.date(), row), coupleId, node.date(), node.slot(), userId, node.mode().name())
                .stream().findFirst().orElse(null);
    }

    private static Entry entry(LocalDate date, ResultSet row) throws SQLException
    {
        int slot = publicSlot(Mode.valueOf(row.getString("mode")), row.getInt("slot_index"));
        return new Entry(date, slot, row.getString("user_id"), row.getString("nickname"),
                Mood.valueOf(row.getString("mood")), row.getString("note"), row.getString("media_id"),
                row.getLong("revision"), row.getObject("captured_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                row.getInt("status") == 1, row.getBoolean("has_thumbnail"));
    }

    @Transactional
    public Day editMood(long coupleId, long userId, LocalDate date, int slot, EditMood request)
    {
        Node node = existingNode(date, slot);
        Validators.videoId(request.mediaId());
        String note = request.note() == null ? "" : request.note();
        if (request.mood() == null || note.codePointCount(0, note.length()) > 500 || request.revision() <= 0)
            throw invalid("心情数据无效");
        zone(coupleId, true);
        Entry current = find(coupleId, userId, node);
        if (current == null || !current.mediaId().equals(request.mediaId())) throw changed();
        if (current.mood() != request.mood() || !current.note().equals(note))
        {
            if (current.revision() != request.revision()) throw changed();
            jdbc.update("""
                    UPDATE suki_log_timeline_entry
                    SET mood=?,note=?,revision=revision+1,updated_at=UTC_TIMESTAMP(3)
                    WHERE couple_id=? AND log_date=? AND slot_index=? AND user_id=? AND mode=?
                    """, request.mood().name(), note, coupleId, date, node.slot(), userId, node.mode().name());
        }
        return day(coupleId, date);
    }

    @Transactional
    public Day delete(long coupleId, long userId, LocalDate date, int slot, String mediaId, long revision)
    {
        Node node = existingNode(date, slot);
        Validators.videoId(mediaId);
        if (revision <= 0) throw invalid("日记节点版本无效");
        zone(coupleId, true);
        Entry current = find(coupleId, userId, node);
        if (current != null)
        {
            if (!current.mediaId().equals(mediaId) || current.revision() != revision) throw changed();
            int removed = jdbc.update("""
                    DELETE FROM suki_log_timeline_entry
                    WHERE couple_id=? AND log_date=? AND slot_index=? AND user_id=? AND mode=?
                    """, coupleId, date, node.slot(), userId, node.mode().name());
            if (removed == 1)
            {
                checkInStats.recordRemoved(coupleId, userId, date);
                points.removeCheckIn(userId, pointKey(coupleId, node), pointReason(node));
            }
        }
        return day(coupleId, date);
    }

    private static Node existingNode(LocalDate date, int slot)
    {
        if (slot < 0 || slot >= 24 + PERIOD_LABELS.length) throw invalid("日记节点无效");
        return slot < 24 ? new Node(date, Mode.HOURLY, slot) : new Node(date, Mode.PERIODS, slot - 24);
    }

    private static String pointKey(long coupleId, Node node)
    {
        return coupleId + "/" + node.date() + "/" + node.mode() + "/" + node.slot();
    }

    private static String pointReason(Node node)
    {
        return node.date() + " · " + slotLabel(node.mode(), node.slot());
    }

    private static ApiException changed()
    {
        return new ApiException(HttpStatus.CONFLICT, "TIMELINE_VERSION_CONFLICT", "此节点已更新，请刷新后重试");
    }

    private Timeline settings(long coupleId, ZoneId zone, Instant now)
    {
        Node node = nodeAt(coupleId, now, zone);
        Pending pending = jdbc.query("""
                SELECT mode,effective_log_date FROM suki_log_timeline_mode
                WHERE couple_id=? AND effective_log_date>=? ORDER BY effective_log_date
                """, (row, index) -> {
                    Mode mode = Mode.valueOf(row.getString("mode"));
                    LocalDate date = row.getObject("effective_log_date", LocalDate.class);
                    return new Pending(mode, date, date.atTime(mode.startHour, 0).atZone(zone).toInstant());
                }, coupleId, now.atZone(zone).toLocalDate()).stream()
                .filter(option -> option.effectiveAt().isAfter(now) && option.mode() != node.mode())
                .findFirst().orElse(null);
        return new Timeline(node.date(), zone.getId(), node.mode(), publicSlot(node.mode(), node.slot()),
                slots(node.mode()), now, pending, 2);
    }

    private Mode modeAt(long coupleId, LocalDate date)
    {
        return jdbc.query("""
                SELECT mode FROM suki_log_timeline_mode WHERE couple_id=? AND effective_log_date<=?
                ORDER BY effective_log_date DESC LIMIT 1
                """, (row, index) -> Mode.valueOf(row.getString(1)), coupleId, date)
                .stream().findFirst().orElse(Mode.HOURLY);
    }

    private ZoneId zone(long coupleId, boolean lock)
    {
        return jdbc.query("SELECT time_zone FROM suki_couple WHERE couple_id=?" + (lock ? " FOR UPDATE" : ""),
                (row, index) -> ZoneId.of(row.getString(1)), coupleId).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COUPLE_NOT_FOUND", "情侣空间不存在"));
    }

    private Node nodeAt(long coupleId, Instant instant, ZoneId zone)
    {
        var time = instant.atZone(zone);
        LocalDate civilDate = time.toLocalDate();
        int hour = time.getHour();
        Mode mode = modeAt(coupleId, civilDate);
        if (hour < mode.startHour) mode = modeAt(coupleId, civilDate.minusDays(1));
        LocalDate logDate = hour < mode.startHour ? civilDate.minusDays(1) : civilDate;
        return new Node(logDate, mode, slotAt(hour, mode));
    }

    private Node publicationNode(long coupleId, LocalDate date, int slot, Instant capturedAt, ZoneId zone, Integer layout)
    {
        if (layout == null || layout == 1)
        {
            // Older offline drafts were addressed using a 06:00 day for both modes.
            var time = capturedAt.atZone(zone);
            int hour = time.getHour();
            LocalDate civilDate = time.toLocalDate();
            LocalDate previousDate = hour < PERIOD_START_HOUR ? civilDate.minusDays(1) : civilDate;
            Mode previousMode = modeAt(coupleId, previousDate);
            int previousSlot = previousMode == Mode.HOURLY ? Math.floorMod(hour - PERIOD_START_HOUR, 24)
                    : slotAt(hour, previousMode);
            if (previousDate.equals(date) && previousSlot == slot)
                return new Node(previousMode == Mode.HOURLY ? civilDate : previousDate, previousMode, slotAt(hour, previousMode));
        }
        Node node = nodeAt(coupleId, capturedAt, zone);
        if (!node.date().equals(date) || publicSlot(node.mode(), node.slot()) != slot)
            throw invalid("拍摄时间与日记节点不一致");
        return node;
    }

    private static int slotAt(int hour, Mode mode)
    {
        if (mode == Mode.HOURLY) return hour;
        int fromStart = Math.floorMod(hour - PERIOD_START_HOUR, 24);
        for (int index = PERIOD_STARTS.length - 1; index > 0; index--)
            if (fromStart >= PERIOD_STARTS[index]) return index;
        return 0;
    }

    private static int publicSlot(Mode mode, int index)
    {
        return mode == Mode.HOURLY ? index : 24 + index;
    }

    private static List<Slot> slots(Mode mode)
    {
        int count = mode == Mode.HOURLY ? 24 : PERIOD_STARTS.length;
        return java.util.stream.IntStream.range(0, count).mapToObj(index -> {
            int start = mode == Mode.HOURLY ? index : PERIOD_START_HOUR + PERIOD_STARTS[index];
            int end = mode == Mode.HOURLY ? index + 1
                    : PERIOD_START_HOUR + (index + 1 == count ? 24 : PERIOD_STARTS[index + 1]);
            return new Slot(publicSlot(mode, index), slotLabel(mode, index),
                    hourLabel(start, 0) + "–" + hourLabel(end - 1, 59), mode, start);
        }).toList();
    }

    public static String slotLabel(Mode mode, int index)
    {
        return mode == Mode.HOURLY ? hourLabel(index, 0) : PERIOD_LABELS[index];
    }

    private static String hourLabel(int offset, int minute)
    {
        return (offset >= 24 ? "次日 " : "") + "%02d:%02d".formatted(offset % 24, minute);
    }

    private static ApiException invalid(String message)
    {
        return Validators.badRequest(ApiErrorCode.INVALID_REQUEST, message);
    }

    public enum Mode {
        HOURLY(0), PERIODS(PERIOD_START_HOUR);

        private final int startHour;
        Mode(int startHour) { this.startHour = startHour; }
    }
    private record Node(LocalDate date, Mode mode, int slot) {}
    public record Slot(int index, String label, String range, Mode mode, int startHour) {}
    public record Pending(Mode mode, LocalDate effectiveDate, Instant effectiveAt) {}
    public record Timeline(LocalDate logDate, String timeZone, Mode mode, int currentSlot,
                           List<Slot> slots, Instant serverTime, Pending pending, int layoutVersion) {}
    public record Save(Instant capturedAt, Mood mood, String note, String mediaId, long revision, Integer layoutVersion) {}
    public record EditMood(Mood mood, String note, String mediaId, long revision) {}
    public record Entry(LocalDate date, int slot, String userId, String nickname, Mood mood, String note, String mediaId,
                        long revision, Instant capturedAt, boolean videoReady, boolean hasThumbnail) {}
    public record Day(LocalDate date, String timeZone, Mode mode, List<Slot> slots, List<Entry> entries, int layoutVersion) {}
    public record Marker(LocalDate date, int total) {}
}
