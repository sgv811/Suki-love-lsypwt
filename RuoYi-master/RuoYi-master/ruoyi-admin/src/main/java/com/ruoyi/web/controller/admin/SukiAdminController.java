package com.ruoyi.web.controller.admin;

import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.constant.ShiroConstants;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.utils.ShiroUtils;
import com.ruoyi.web.controller.media.SukiVideoStorage;
import com.ruoyi.web.controller.suki.SukiHealthController;
import com.sun.management.OperatingSystemMXBean;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.shiro.SecurityUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Suki 后台管理")
public class SukiAdminController
{
    private static final String VIDEO_ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Set<String> TABLES = Set.of(
            "suki_user", "suki_couple", "suki_couple_member", "suki_couple_invite", "suki_media", "suki_log_entry",
            "sys_user", "sys_role", "sys_menu", "sys_dept", "sys_post", "sys_config", "sys_dict_type",
            "sys_dict_data", "sys_user_role", "sys_role_menu", "sys_role_dept", "sys_user_post",
            "sys_logininfor", "sys_oper_log", "sys_user_online");
    private static final Set<String> HIDDEN = Set.of(
            "password", "password_hash", "salt", "code_hash", "content_hash", "object_key", "thumbnail_key", "session_data",
            "sessionId", "oper_param", "json_result", "error_msg");
    private static final Set<String> MOODS = Set.of("Love", "Happy", "Sad", "Calm", "Irritated", "Tired", "Angry", "Excited");

    private final JdbcTemplate jdbc;
    private final SukiHealthController health;
    private final SukiVideoStorage storage;

    public SukiAdminController(JdbcTemplate jdbc, SukiHealthController health, SukiVideoStorage storage)
    {
        this.jdbc = jdbc;
        this.health = health;
        this.storage = storage;
    }

    @GetMapping("/videos/{id}")
    @Log(title = "SukiLog 视频下载", businessType = BusinessType.OTHER)
    @Operation(summary = "下载 SukiLog 视频", description = "超级管理员按视频 UUID 下载已写入 OSS 的 MP4，并记录后台操作日志。")
    @ApiResponse(responseCode = "200", description = "MP4 附件", content = @Content(
            mediaType = SukiVideoStorage.VIDEO_TYPE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "视频不存在或尚未上传完成")
    public void downloadVideo(@PathVariable String id, HttpServletResponse response) throws IOException
    {
        requireAdmin();
        if (!id.matches(VIDEO_ID))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "视频 ID 格式无效");
        }
        var keys = jdbc.queryForList("SELECT object_key FROM suki_media WHERE media_id = ? AND status = 1",
                String.class, id);
        if (keys.isEmpty())
        {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "视频不存在或尚未上传完成");
        }
        storage.download(keys.get(0), id, response);
    }

    @GetMapping("/diary/media/{id}/thumbnail")
    @Operation(summary = "查看日记视频首帧缩略图", description = "超级管理员读取已发布日记视频的低分辨率首帧缩略图；旧视频未生成缩略图时返回 404。")
    @ApiResponse(responseCode = "200", description = "JPEG 首帧缩略图", content = @Content(mediaType = "image/jpeg",
            schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "缩略图不存在")
    public void diaryThumbnail(@PathVariable String id, HttpServletResponse response) throws IOException
    {
        requireAdmin();
        if (!id.matches(VIDEO_ID)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "视频 ID 格式无效");
        var keys = jdbc.queryForList("SELECT thumbnail_key FROM suki_media WHERE media_id=? AND status=1 AND thumbnail_key IS NOT NULL",
                String.class, id);
        if (keys.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "缩略图尚未生成");
        storage.downloadThumbnail(keys.get(0), response);
    }

    @GetMapping("/session")
    @Operation(summary = "读取管理会话", description = "使用 Shiro 登录 Cookie。返回管理员账号和后台写操作使用的 X-CSRF-Token。")
    public Map<String, String> session()
    {
        requireAdmin();
        var session = SecurityUtils.getSubject().getSession();
        synchronized (this)
        {
            Object token = session.getAttribute(ShiroConstants.CSRF_TOKEN);
            if (token == null)
            {
                token = UUID.randomUUID().toString();
                session.setAttribute(ShiroConstants.CSRF_TOKEN, token);
            }
            return Map.of("username", ShiroUtils.getLoginName(), "csrfToken", token.toString());
        }
    }

    @GetMapping("/monitor")
    @Operation(summary = "查看服务器监控", description = "采集 Java 后端所在机器的 CPU、内存、运行目录磁盘、JVM 及 MySQL 和 Redis 连通性。")
    public Map<String, Object> monitor()
    {
        requireAdmin();
        var os = ManagementFactory.getOperatingSystemMXBean();
        var runtime = Runtime.getRuntime();
        var storage = new File(".").getAbsoluteFile();
        var snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("sampledAt", Instant.now());
        snapshot.put("os", os.getName() + " " + os.getArch());
        snapshot.put("javaVersion", System.getProperty("java.version"));
        snapshot.put("cores", os.getAvailableProcessors());
        snapshot.put("uptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());
        snapshot.put("heapUsed", runtime.totalMemory() - runtime.freeMemory());
        snapshot.put("heapMax", runtime.maxMemory());
        snapshot.put("diskFree", storage.getUsableSpace());
        snapshot.put("diskTotal", storage.getTotalSpace());
        if (os instanceof OperatingSystemMXBean system)
        {
            snapshot.put("cpuLoad", system.getCpuLoad());
            snapshot.put("memoryTotal", system.getTotalMemorySize());
            snapshot.put("memoryFree", system.getFreeMemorySize());
        }
        snapshot.put("health", health.health().getBody());
        return snapshot;
    }

    @GetMapping("/tables")
    @Operation(summary = "列出后台可查看的数据表", description = "返回当前 MySQL 库中的项目表名及 SQL 表注释。")
    public List<Map<String, Object>> tables()
    {
        requireAdmin();
        return jdbc.queryForList("""
                SELECT TABLE_NAME AS name, TABLE_COMMENT AS label FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' ORDER BY TABLE_NAME
                """).stream().filter(table -> TABLES.contains(table.get("name"))).toList();
    }

    @GetMapping("/tables/{table}")
    @Operation(summary = "分页查看表数据", description = "table 为表目录中的名称。page 从 1 开始，size 最大 100。返回字段中文备注和数据，主键和大整数按文本保留精度。")
    public TablePage rows(@PathVariable String table, @RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "20") int size)
    {
        requireAdmin();
        if (!TABLES.contains(table) || page < 1 || size < 1 || size > 100)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "表名或分页参数无效");
        }
        List<Column> fields = jdbc.query("""
                SELECT COLUMN_NAME, COLUMN_COMMENT, COLUMN_KEY, DATA_TYPE
                FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?
                ORDER BY ORDINAL_POSITION
                """, (rs, index) -> new Column(rs.getString(1), rs.getString(2), "PRI".equals(rs.getString(3)),
                rs.getString(4)), table).stream()
                .filter(field -> field.name().matches("[a-zA-Z0-9_]+") && !HIDDEN.contains(field.name()))
                .toList();
        if (fields.isEmpty())
        {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "数据表不存在或尚未初始化");
        }
        List<String> select = new ArrayList<>();
        List<String> order = new ArrayList<>();
        for (Column field : fields)
        {
            String name = "`" + field.name() + "`";
            select.add(field.key() || List.of("bigint", "decimal", "date", "datetime", "timestamp").contains(field.type())
                    ? "CAST(" + name + " AS CHAR) AS " + name : name);
            if (!"suki_media".equals(table) && field.key()) order.add(name + " DESC");
        }
        if ("suki_media".equals(table))
        {
            order.add("`created_at` DESC");
            order.add("`media_id` DESC");
        }
        else if (order.isEmpty()) order.add("`" + fields.get(0).name() + "` DESC");
        String from = " FROM `" + table + "`";
        long total = jdbc.queryForObject("SELECT COUNT(*)" + from, Long.class);
        var rows = jdbc.queryForList("SELECT " + String.join(",", select) + from + " ORDER BY "
                + String.join(",", order) + " LIMIT ? OFFSET ?", size, (long) (page - 1) * size);
        return new TablePage(fields, rows, total);
    }

    @GetMapping("/diary/month")
    @Operation(summary = "查看 SukiLog 月历", description = "按情侣空间 ID 和月份返回当月日记日期、作者、心情、文字及关联视频；月份使用 yyyy-MM 格式。")
    public List<CalendarEntry> diaryMonth(@RequestParam long coupleId, @RequestParam String month)
    {
        requireAdmin();
        if (coupleId < 1 || !month.matches("[0-9]{4}-(0[1-9]|1[0-2])"))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "情侣空间 ID 或月份格式无效");
        }
        try
        {
            LocalDate start = LocalDate.parse(month + "-01");
            return jdbc.query("""
                    SELECT e.couple_id, e.user_id, u.nickname, e.log_date, e.mood, e.note, e.media_id
                    FROM suki_log_entry e INNER JOIN suki_user u ON u.user_id=e.user_id
                    WHERE e.couple_id=? AND e.log_date>=? AND e.log_date<? ORDER BY e.log_date, e.user_id
                    """, (rs, index) -> new CalendarEntry(rs.getLong("couple_id"), rs.getLong("user_id"),
                    rs.getString("nickname"), rs.getDate("log_date").toLocalDate(), rs.getString("mood"),
                    rs.getString("note"), rs.getString("media_id")), coupleId, start,
                    start.plusMonths(1));
        }
        catch (java.time.DateTimeException error)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份格式无效");
        }
    }

    @PostMapping("/logs")
    @Log(title = "SukiLog 数据管理", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @Operation(summary = "新增 SukiLog 日记", description = "创建一条心情日记，新增要求视频由该成员上传且已写入 OSS。请求需携带 X-CSRF-Token。")
    public Map<String, Boolean> createLog(@RequestBody LogRow row,
                                          @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        return writeLog("add", row, token);
    }

    @PutMapping("/logs")
    @Log(title = "SukiLog 数据管理", businessType = BusinessType.UPDATE, isSaveRequestData = false)
    @Operation(summary = "更新 SukiLog 日记", description = "按情侣空间、用户和日期主键更新心情日记；关联视频必须由该成员上传且已写入 OSS。请求需携带 X-CSRF-Token。")
    public Map<String, Boolean> updateLog(@RequestBody LogRow row,
                                          @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        return writeLog("edit", row, token);
    }

    @DeleteMapping("/logs/{coupleId}/{userId}/{logDate}")
    @Log(title = "SukiLog 数据管理", businessType = BusinessType.DELETE, isSaveRequestData = false)
    @Operation(summary = "删除 SukiLog 日记", description = "按情侣空间、用户和日期主键删除一条日记；不会删除关联视频。请求需携带 X-CSRF-Token。")
    public Map<String, Boolean> deleteLog(@PathVariable long coupleId, @PathVariable long userId,
                                          @PathVariable LocalDate logDate,
                                          @RequestHeader(ShiroConstants.X_CSRF_TOKEN) String token)
    {
        return writeLog("remove", new LogRow(coupleId, userId, logDate, null, null, null), token);
    }

    private Map<String, Boolean> writeLog(String action, LogRow row, String token)
    {
        requireAdmin();
        Object expected = SecurityUtils.getSubject().getSession().getAttribute(ShiroConstants.CSRF_TOKEN);
        if (expected == null || !MessageDigest.isEqual(expected.toString().getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8)))
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请刷新管理会话");
        }
        if (row.coupleId() <= 0 || row.userId() <= 0 || row.logDate() == null
                || !Set.of("add", "edit", "remove").contains(action))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "操作或记录主键无效");
        }
        if ("remove".equals(action))
        {
            return changed(jdbc.update("DELETE FROM suki_log_entry WHERE couple_id = ? AND user_id = ? AND log_date = ?",
                    row.coupleId(), row.userId(), row.logDate()));
        }
        if (row.mood() == null || !MOODS.contains(row.mood()) || row.note() == null || row.note().length() > 500
                || row.mediaId() == null || !row.mediaId().matches(VIDEO_ID))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请检查心情、文字长度和视频 ID");
        }
        try
        {
            if ("add".equals(action))
            {
                return changed(jdbc.update("""
                        INSERT INTO suki_log_entry (couple_id,user_id,log_date,mood,note,media_id,updated_at)
                        SELECT m.couple_id,m.owner_id,?,?,?,m.media_id,UTC_TIMESTAMP(3) FROM suki_media m
                        INNER JOIN suki_couple_member c ON c.couple_id=m.couple_id AND c.user_id=m.owner_id
                        WHERE m.media_id=? AND m.couple_id=? AND m.owner_id=? AND m.status=1
                        """, row.logDate(), row.mood(), row.note(), row.mediaId(), row.coupleId(), row.userId()));
            }
            return changed(jdbc.update("""
                    UPDATE suki_log_entry e INNER JOIN suki_media m
                      ON m.couple_id=e.couple_id AND m.owner_id=e.user_id AND m.media_id=? AND m.status=1
                    SET e.mood=?,e.note=?,e.media_id=m.media_id,e.updated_at=UTC_TIMESTAMP(3)
                    WHERE e.couple_id=? AND e.user_id=? AND e.log_date=?
                    """, row.mediaId(), row.mood(), row.note(), row.coupleId(), row.userId(), row.logDate()));
        }
        catch (DataIntegrityViolationException error)
        {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "记录已存在或关联数据已变更");
        }
    }

    private static Map<String, Boolean> changed(int rows)
    {
        if (rows == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "记录不存在或视频尚未就绪");
        return Map.of("saved", true);
    }

    private static void requireAdmin()
    {
        if (!SecurityUtils.getSubject().isAuthenticated() || !ShiroUtils.isAdmin())
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要超级管理员会话");
        }
    }

    public record Column(String name, String label, boolean key, String type) {}
    public record TablePage(List<Column> columns, List<Map<String, Object>> rows, long total) {}
    public record CalendarEntry(long coupleId, long userId, String nickname, LocalDate logDate,
                               String mood, String note, String mediaId) {}
    public record LogRow(long coupleId, long userId, LocalDate logDate, String mood, String note, String mediaId) {}
}
