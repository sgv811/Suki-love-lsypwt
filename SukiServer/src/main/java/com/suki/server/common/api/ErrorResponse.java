package com.suki.server.common.api;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一错误响应。
 */
@Schema(description = "统一错误响应")
public record ErrorResponse(
        @Schema(description = "机器可读错误码", example = "ACCESS_INVALID") String code,
        @Schema(description = "中文提示") String message)
{
}