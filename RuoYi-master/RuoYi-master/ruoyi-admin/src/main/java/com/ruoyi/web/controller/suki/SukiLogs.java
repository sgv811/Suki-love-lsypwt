package com.ruoyi.web.controller.suki;

import com.ruoyi.web.controller.media.SukiVideoStorage;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SukiLogs
{
    private static final String ENTRY_FIELDS = """
            SELECT e.user_id, e.log_date, e.mood, e.note, e.media_id, m.duration_ms, e.updated_at
            FROM suki_log_entry e INNER JOIN suki_media m ON m.media_id = e.media_id
            WHERE e.couple_id = ? AND e.log_date = ?
            """;

    private final JdbcTemplate jdbc;
    private final SukiVideoStorage storage;

    SukiLogs(JdbcTemplate jdbc, SukiVideoStorage storage)
    {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    MediaReceipt upload(long coupleId, long userId, String id, Integer durationMs, SukiVideoStorage.Upload upload)
    {
        String key = "sukilog/videos/accounts/" + userId + "/" + id + ".mp4";
        jdbc.update("""
                INSERT INTO suki_media (media_id, couple_id, owner_id, object_key, content_hash, size_bytes, duration_ms, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP()) ON DUPLICATE KEY UPDATE media_id = media_id
                """, id, coupleId, userId, key, upload.hash(), upload.size(), durationMs);
        Media media = ownedMedia(coupleId, userId, id);
        if (media.size() != upload.size() || !MessageDigest.isEqual(media.hash(), upload.hash()))
        {
            throw new SukiApiException(HttpStatus.CONFLICT, "UPLOAD_CONTENT_MISMATCH", "不同内容请使用新的上传 UUID");
        }
        if (!media.ready())
        {
            // Parallel retries can only upload the same bytes to this immutable object key.
            storage.put(media.key(), upload);
            jdbc.update("UPDATE suki_media SET status = 1 WHERE media_id = ? AND owner_id = ?", id, userId);
        }
        jdbc.update("UPDATE suki_media SET created_at = UTC_TIMESTAMP() WHERE media_id = ? AND couple_id = ? AND owner_id = ?",
                id, coupleId, userId);
        return new MediaReceipt(id, media.size(), media.durationMs(), SukiVideoStorage.VIDEO_TYPE);
    }

    void uploadThumbnail(long coupleId, long userId, String id, byte[] image)
    {
        Media media = ownedMedia(coupleId, userId, id);
        if (!media.ready()) throw new SukiApiException(HttpStatus.CONFLICT, "MEDIA_NOT_READY", "请先上传视频文件");
        String key = "sukilog/videos/accounts/" + userId + "/" + id + "-thumb.jpg";
        storage.putThumbnail(key, image);
        jdbc.update("UPDATE suki_media SET thumbnail_key=? WHERE media_id=? AND couple_id=? AND owner_id=? AND status=1",
                key, id, coupleId, userId);
    }

    String readableKey(long coupleId, long userId, String id)
    {
        return jdbc.query("""
                SELECT m.object_key FROM suki_media m WHERE m.media_id = ? AND m.couple_id = ? AND m.status = 1
                AND (m.owner_id = ? OR EXISTS (
                    SELECT 1 FROM suki_log_entry e WHERE e.media_id = m.media_id AND e.couple_id = m.couple_id
                    AND e.user_id = m.owner_id))
                """, (rs, n) -> rs.getString(1), id, coupleId, userId)
                .stream().findFirst().orElseThrow(SukiLogs::mediaMissing);
    }

    @Transactional
    public Entry save(long coupleId, long userId, LocalDate date, Mood mood, String note, String mediaId)
    {
        if (!ownedMedia(coupleId, userId, mediaId).ready())
        {
            throw new SukiApiException(HttpStatus.CONFLICT, "UPLOAD_NOT_READY", "请先完成视频上传");
        }
        jdbc.update("""
                INSERT INTO suki_log_entry (couple_id, user_id, log_date, mood, note, media_id, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(3))
                ON DUPLICATE KEY UPDATE mood = VALUES(mood), note = VALUES(note),
                    media_id = VALUES(media_id), updated_at = VALUES(updated_at)
                """, coupleId, userId, date, mood.name(), note, mediaId);
        return entries(coupleId, date).stream().filter(entry -> entry.userId() == userId).findFirst().orElseThrow();
    }

    Day day(long coupleId, LocalDate date)
    {
        List<Entry> entries = entries(coupleId, date);
        return new Day(date, entries.size() == 2, entries);
    }

    List<CalendarEntry> calendar(long coupleId, YearMonth month)
    {
        return jdbc.query("""
                SELECT log_date, user_id, mood FROM suki_log_entry
                WHERE couple_id = ? AND log_date BETWEEN ? AND ?
                ORDER BY log_date, user_id
                """, (rs, n) -> new CalendarEntry(rs.getObject(1, LocalDate.class), rs.getLong(2), Mood.valueOf(rs.getString(3))),
                coupleId, month.atDay(1), month.atEndOfMonth());
    }

    private List<Entry> entries(long coupleId, LocalDate date)
    {
        return jdbc.query(ENTRY_FIELDS + " ORDER BY e.user_id", (rs, n) -> new Entry(rs.getLong(1),
                rs.getObject(2, LocalDate.class), Mood.valueOf(rs.getString(3)), rs.getString(4), rs.getString(5),
                rs.getObject(6, Integer.class), rs.getObject(7, LocalDateTime.class).toInstant(ZoneOffset.UTC)), coupleId, date);
    }

    private Media ownedMedia(long coupleId, long userId, String id)
    {
        return jdbc.query("""
                SELECT object_key, content_hash, size_bytes, duration_ms, status
                FROM suki_media WHERE media_id = ? AND couple_id = ? AND owner_id = ?
                """,
                (rs, n) -> new Media(rs.getString("object_key"), rs.getBytes("content_hash"), rs.getLong("size_bytes"),
                        rs.getObject("duration_ms", Integer.class), rs.getInt("status") == 1), id, coupleId, userId)
                .stream().findFirst().orElseThrow(SukiLogs::mediaMissing);
    }

    private static SukiApiException mediaMissing()
    {
        return new SukiApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "未找到可访问的视频");
    }

    private record Media(String key, byte[] hash, long size, Integer durationMs, boolean ready) {}

    public enum Mood { Love, Happy, Sad, Calm, Irritated, Tired, Angry, Excited }

    public record MediaReceipt(String id, long size, Integer durationMs, String contentType) {}

    public record Entry(long userId, LocalDate date, Mood mood, String note, String mediaId, Integer durationMs, Instant updatedAt) {}

    public record CalendarEntry(LocalDate date, long userId, Mood mood) {}

    public record Day(LocalDate date, boolean exportReady, List<Entry> entries) {}
}
