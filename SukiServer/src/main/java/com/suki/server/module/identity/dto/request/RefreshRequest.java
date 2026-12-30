package com.suki.server.module.identity.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 刷新令牌请求。
 */
@Schema(description = "刷新令牌请求")
public record RefreshRequest(
        @Schema(description = "登录或上次刷新返回的 refreshToken") String refreshToken,
        @Schema(description = "本次刷新操作的 UUID，60 秒内重试请复用同一个值") UUID requestId)
{
}