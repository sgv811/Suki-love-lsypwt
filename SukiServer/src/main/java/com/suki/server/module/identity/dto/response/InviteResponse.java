package com.suki.server.module.identity.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 情侣邀请码。
 */
@Schema(description = "情侣邀请码")
public record InviteResponse(
        @Schema(description = "四位数字邀请码", example = "0042") String code,
        @Schema(description = "有效时长（秒）", example = "600") int expiresInSeconds)
{
}