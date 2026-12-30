package com.suki.server.module.health.controller;

import com.suki.server.module.health.dto.HealthResponse;
import com.suki.server.module.health.service.HealthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * App 服务状态。
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "Suki App 服务状态", description = "客户端切换后端地址时用于探测服务是否在线。")
public class HealthController
{
    private final HealthService healthService;

    @Operation(summary = "检查 App 服务是否在线", description = "无需登录。MySQL 可用时返回 200，不可用时返回 503。redis 字段为客户端兼容保留，固定为 false。")
    @ApiResponse(responseCode = "200", description = "App 服务可用")
    @ApiResponse(responseCode = "503", description = "Java 已响应，但 MySQL 暂不可用")
    @GetMapping(value = "/api/v1/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<HealthResponse> health()
    {
        boolean database = healthService.databaseReachable();
        boolean online = database;
        return ResponseEntity.status(online ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(new HealthResponse("suki-app", online, database, false));
    }
}