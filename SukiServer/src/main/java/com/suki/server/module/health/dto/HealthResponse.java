package com.suki.server.module.health.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 服务健康状态。
 */
@Schema(description = "服务健康状态")
public record HealthResponse(
        @Schema(description = "服务标识，固定为 suki-app", example = "suki-app") String service,
        @Schema(description = "服务是否可用") boolean online,
        @Schema(description = "MySQL 是否可用") boolean database,
        @Schema(description = "兼容字段，新后端不使用 Redis，固定为 false") boolean redis)
{
}