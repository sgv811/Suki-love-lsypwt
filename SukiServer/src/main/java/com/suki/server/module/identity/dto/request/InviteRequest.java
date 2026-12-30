package com.suki.server.module.identity.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 情侣邀请码请求。
 */
@Schema(description = "情侣邀请码请求")
public record InviteRequest(
        @Schema(description = "四位数字邀请码，创建时可省略以随机生成", pattern = "^[0-9]{4}$", example = "0042") String code)
{
}