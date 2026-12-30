package com.suki.server.module.identity.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 登录请求。
 */
@Schema(description = "登录请求")
public record LoginRequest(
        @Schema(description = "登录账号", example = "suki_a") String username,
        @Schema(description = "登录密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY) String password)
{
}