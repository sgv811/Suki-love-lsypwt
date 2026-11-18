package com.ruoyi.web.controller.suki;

import com.ruoyi.common.annotation.Anonymous;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.function.BooleanSupplier;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Anonymous
@RestController
@Tag(name = "Suki App 服务状态")
public class SukiHealthController
{
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;

    public SukiHealthController(StringRedisTemplate redis, JdbcTemplate jdbc)
    {
        this.redis = redis;
        this.jdbc = jdbc;
    }

    @Operation(summary = "检查 App 服务是否在线", description = "无需登录。MySQL 和 Redis 均可用时返回 200，任一不可用时返回 503。")
    @ApiResponse(responseCode = "200", description = "App 服务可用", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "503", description = "Java 已响应，但 MySQL 或 Redis 暂不可用",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = Status.class)))
    @GetMapping(value = "/api/v1/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Status> health()
    {
        boolean database = reachable(() -> Integer.valueOf(1).equals(jdbc.queryForObject("SELECT 1", Integer.class)));
        boolean sessions = reachable(() -> "PONG".equals(redis.execute(
                (RedisCallback<String>) connection -> connection.ping())));
        boolean online = database && sessions;
        return ResponseEntity.status(online ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore()).body(new Status("suki-app", online, database, sessions));
    }

    private static boolean reachable(BooleanSupplier probe)
    {
        try
        {
            return probe.getAsBoolean();
        }
        catch (DataAccessException ignored)
        {
            return false;
        }
    }

    @Schema(name = "AppHealth")
    public record Status(String service, boolean online, boolean database, boolean redis) {}
}
