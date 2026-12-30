package com.suki.server.module.identity.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 注册请求。
 */
@Schema(description = "注册请求")
public record RegisterRequest(
        @Schema(description = "登录账号，3 到 32 位字母、数字、下划线、点或连字符", example = "suki_a") String username,
        @Schema(description = "登录密码", format = "password", accessMode = Schema.AccessMode.WRITE_ONLY) String password)
{
}