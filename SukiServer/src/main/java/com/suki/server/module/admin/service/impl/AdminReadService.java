package com.suki.server.module.admin.service.impl;

import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.sukilog.service.impl.TimelineService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminReadService
{
    private static final String USERS = """
            SELECT CAST(user_id AS CHAR) AS userId, username, nickname, `role`, CAST(points AS CHAR) AS points,
                   IF(status=1,'ACTIVE','DISABLED') AS status, created_at AS createdAt
            FROM suki_user
            """;
    private static final String COUPLES = """
            SELECT CAST(c.couple_id AS CHAR) AS coupleId, CAST(a.user_id AS CHAR) AS firstMember,
                   CAST(b.user_id AS CHAR) AS secondMember,
                   IF(a.user_id IS NOT NULL AND b.user_id IS NOT NULL,'BOUND','PENDING') AS status,
                   c.created_at AS createdAt, c.time_zone AS timeZone,
                   COALESCE(s.member1_count,0) AS firstCheckIns, COALESCE(s.member2_count,0) AS secondCheckIns,
                   COALESCE(s.shared_days,0) AS sharedDays
            FROM suki_couple c
            LEFT JOIN suki_couple_member a ON a.couple_id=c.couple_id AND a.member_slot=1
            LEFT JOIN suki_couple_member b ON b.couple_id=c.couple_id AND b.member_slot=2
            LEFT JOIN suki_log_check_in_stats s ON s.couple_id=c.couple_id
            """;
    private static final String MEDIA = """
            SELECT media_id AS fileId, 'VIDEO' AS type, CAST(owner_id AS CHAR) AS uploaderId,
                   size_bytes AS sizeBytes, IF(status=1,'READY','PENDING') AS status, created_at AS recordedAt,
                   duration_ms AS durationMs, CAST(couple_id AS CHAR) AS coupleId, NULL AS albumId
            FROM suki_media
            UNION ALL
            SELECT p.photo_id, 'PHOTO', CAST(p.uploader_id AS CHAR), p.size_bytes,
                   CASE WHEN p.state=2 THEN 'CLEANUP' WHEN p.state=0 THEN 'PENDING'
                        WHEN p.thumbnail_key IS NULL THEN 'THUMBNAIL' ELSE 'READY' END, p.updated_at,
                   NULL, CAST(a.couple_id AS CHAR), p.album_id
            FROM suki_album_photo p JOIN suki_album a ON a.album_id=p.album_id
            """;

    private static final Map<String, View> VIEWS = Map.of(
            "users", new View(USERS, "1=1", "createdAt DESC, CAST(userId AS UNSIGNED) DESC",
                    List.of("username", "nickname", "userId"), List.of("role", "status")),
            "couples", new View(COUPLES, "1=1", "createdAt DESC, CAST(coupleId AS UNSIGNED) DESC",
                    List.of("coupleId", "firstMember", "secondMember"), List.of("status")),
            "journals", new View("""
                    SELECT log_date AS logDate, CAST(couple_id AS CHAR) AS coupleId,
                           CAST(user_id AS CHAR) AS userId, media_id AS fileId, updated_at AS updatedAt,
                           'LEGACY' AS timelineMode, NULL AS slotIndex, NULL AS capturedAt, mood, note
                    FROM suki_log_entry
                    UNION ALL
                    SELECT log_date, CAST(couple_id AS CHAR), CAST(user_id AS CHAR), media_id, updated_at,
                           mode, slot_index, captured_at, mood, note
                    FROM suki_log_timeline_entry
                    """, "1=1", "logDate DESC, updatedAt DESC, coupleId, userId, timelineMode, slotIndex",
                    List.of("userId", "coupleId", "fileId"), List.of()),
            "albums", new View("""
                    SELECT a.album_id AS albumId, CAST(a.couple_id AS CHAR) AS coupleId, a.name,
                           (SELECT COUNT(*) FROM suki_album_photo p WHERE p.album_id=a.album_id AND p.state=1) AS photoCount,
                           (SELECT p.photo_id FROM suki_album_photo p WHERE p.album_id=a.album_id AND p.state=1
                            ORDER BY p.capture_date DESC,p.uploaded_at DESC,p.photo_id DESC LIMIT 1) AS coverId,
                           a.created_at AS createdAt
                    FROM suki_album a
                    """, "1=1", "createdAt DESC, albumId", List.of("albumId", "coupleId", "name"), List.of()),
            "media", new View(MEDIA, "1=1", "recordedAt DESC, type, fileId",
                    List.of("fileId", "uploaderId", "coupleId", "albumId"), List.of("type", "status")),
            "points", new View("""
                    SELECT p.id AS entryId, p.user_id AS userId, u.username,
                           p.kind, p.delta, p.reason, p.admin_id AS adminId,
                           p.check_in_key AS checkInKey, p.created_at AS createdAt
                    FROM suki_points_entry p JOIN suki_user u ON u.user_id=p.user_id
                    """, "1=1", "entryId DESC", List.of("username", "userId", "entryId"), List.of("kind")),
            "admins", new View(USERS, "`role`='ADMIN'", "createdAt DESC, CAST(userId AS UNSIGNED) DESC",
                    List.of("username", "nickname", "userId"), List.of("status")),
            "sessions", new View("""
                    SELECT s.session_id AS sessionId, u.username, CAST(s.user_id AS CHAR) AS accountId,
                           s.created_at AS createdAt, s.last_used_at AS lastUsedAt,
                           s.refresh_expires_at AS expiresAtSeconds,
                           CASE WHEN s.revoked=1 OR u.status<>1 OR u.`role`<>'ADMIN' THEN 'REVOKED'
                                WHEN s.refresh_expires_at<=UNIX_TIMESTAMP() THEN 'EXPIRED' ELSE 'ACTIVE' END AS status
                    FROM suki_auth_session s
                    JOIN suki_user u ON u.user_id=s.user_id
                    WHERE s.purpose='ADMIN'
                    """, "1=1", "lastUsedAt DESC, sessionId", List.of("sessionId", "username"), List.of("status"))
    );

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public Summary overview()
    {
        return jdbc.queryForObject("""
                SELECT u.users, u.active_users, u.users-u.active_users AS disabled_users, u.admins,
                       c.bound_couples, c.couples-c.bound_couples AS pending_couples,
                       (SELECT COUNT(*) FROM suki_log_timeline_entry) AS timeline_entries,
                       (SELECT COUNT(*) FROM suki_log_entry) AS legacy_entries,
                       (SELECT COUNT(*) FROM suki_album) AS albums,
                       v.videos, p.photos, v.videos+p.photos AS media_files, v.ready_videos, p.ready_photos,
                       v.pending_videos+p.pending_photos AS pending_uploads, p.pending_thumbnails, p.pending_cleanup,
                       v.ready_bytes+p.ready_bytes AS ready_media_bytes,
                       (SELECT COUNT(*) FROM suki_album_object_cleanup) AS cleanup_tasks,
                       (SELECT MAX(version) FROM suki_schema_version) AS schema_version
                FROM (SELECT COUNT(*) AS users, COUNT(CASE WHEN status=1 THEN 1 END) AS active_users,
                             COUNT(CASE WHEN `role`='ADMIN' AND status=1 THEN 1 END) AS admins FROM suki_user) u
                CROSS JOIN (SELECT COUNT(*) AS couples, COUNT(CASE WHEN a.user_id IS NOT NULL AND b.user_id IS NOT NULL
                                                               THEN 1 END) AS bound_couples
                            FROM suki_couple c
                            LEFT JOIN suki_couple_member a ON a.couple_id=c.couple_id AND a.member_slot=1
                            LEFT JOIN suki_couple_member b ON b.couple_id=c.couple_id AND b.member_slot=2) c
                CROSS JOIN (SELECT COUNT(*) AS videos, COUNT(CASE WHEN status=1 THEN 1 END) AS ready_videos,
                                   COUNT(CASE WHEN status=0 THEN 1 END) AS pending_videos,
                                   COALESCE(SUM(CASE WHEN status=1 THEN size_bytes END),0) AS ready_bytes
                            FROM suki_media) v
                CROSS JOIN (SELECT COUNT(*) AS photos, COUNT(CASE WHEN state=1 THEN 1 END) AS ready_photos,
                                   COUNT(CASE WHEN state=0 THEN 1 END) AS pending_photos,
                                   COUNT(CASE WHEN state=1 AND thumbnail_key IS NULL THEN 1 END) AS pending_thumbnails,
                                   COUNT(CASE WHEN state=2 THEN 1 END) AS pending_cleanup,
                                   COALESCE(SUM(CASE WHEN state=1 THEN size_bytes END),0) AS ready_bytes
                            FROM suki_album_photo) p
                """, (row, index) -> new Summary(row.getLong("users"), row.getLong("active_users"),
                        row.getLong("disabled_users"), row.getLong("admins"), row.getLong("bound_couples"),
                        row.getLong("pending_couples"), row.getLong("timeline_entries"), row.getLong("legacy_entries"),
                        row.getLong("albums"), row.getLong("videos"), row.getLong("photos"), row.getLong("media_files"),
                        row.getLong("ready_videos"), row.getLong("ready_photos"), row.getLong("pending_uploads"),
                        row.getLong("pending_thumbnails"), row.getLong("pending_cleanup"), row.getLong("ready_media_bytes"),
                        row.getLong("cleanup_tasks"), row.getObject("schema_version", Integer.class)));
    }

    @Transactional(readOnly = true)
    public Page list(String key, int page, int size, String search, Map<String, String> query)
    {
        View view = VIEWS.get(key);
        if (view == null)
        {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiErrorCode.INVALID_REQUEST, "列表不存在");
        }
        String keyword = search.strip().toLowerCase(Locale.ROOT);
        if (page < 1 || (size != 10 && size != 20 && size != 50) || keyword.length() > 100)
        {
            throw new ApiException(HttpStatus.BAD_REQUEST, ApiErrorCode.INVALID_REQUEST, "无效的分页或搜索参数");
        }

        StringBuilder from = new StringBuilder("FROM (").append(view.sql()).append(") admin_rows WHERE ").append(view.condition());
        List<Object> args = new ArrayList<>();
        if (!keyword.isEmpty())
        {
            from.append(" AND (").append(view.search().stream()
                    .map(column -> "LOCATE(?, LOWER(" + column + ")) > 0")
                    .collect(Collectors.joining(" OR "))).append(')');
            view.search().forEach(column -> args.add(keyword));
        }
        for (String field : view.filters())
        {
            String value = query.get(field);
            if (value != null && !value.isBlank())
            {
                from.append(" AND `").append(field).append("`=?");
                args.add(value);
            }
        }

        long total = count(from.toString(), args.toArray());
        int current = (int) Math.min(page, Math.max(1, (total + size - 1) / size));
        args.add(size);
        args.add((long) (current - 1) * size);
        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT * " + from + " ORDER BY " + view.order() + " LIMIT ? OFFSET ?", args.toArray());
        if ("journals".equals(key))
        {
            for (Map<String, Object> row : items)
            {
                if (row.get("slotIndex") instanceof Number slot)
                    row.put("slotLabel", TimelineService.slotLabel(
                            TimelineService.Mode.valueOf(row.get("timelineMode").toString()), slot.intValue()));
            }
        }
        if ("points".equals(key))
        {
            var integerColumns = List.of("entryId", "userId", "delta", "adminId");
            items.forEach(row -> integerColumns.forEach(column ->
                    row.computeIfPresent(column, (name, value) -> value.toString())));
        }
        return new Page(items, total, current, size);
    }

    private long count(String from, Object... args)
    {
        return jdbc.queryForObject("SELECT COUNT(*) " + from, Long.class, args);
    }

    private record View(String sql, String condition, String order, List<String> search, List<String> filters) {}

    public record Page(List<Map<String, Object>> items, long total, int page, int size) {}

    public record Summary(long users, long activeUsers, long disabledUsers, long admins, long boundCouples,
                          long pendingCouples, long timelineEntries, long legacyEntries, long albums, long videos,
                          long photos, long mediaFiles, long readyVideos, long readyPhotos, long pendingUploads,
                          long pendingThumbnails, long pendingCleanup, long readyMediaBytes, long cleanupTasks,
                          Integer schemaVersion) {}
}
