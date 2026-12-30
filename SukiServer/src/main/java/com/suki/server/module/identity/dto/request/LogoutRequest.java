package com.suki.server.module.identity.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 退出登录请求，可只提交刷新令牌。
 */
@Schema(description = "退出登录请求")
public record LogoutRequest(
        @Schema(description = "需要吊销的 refreshToken") String refreshToken)
{
}