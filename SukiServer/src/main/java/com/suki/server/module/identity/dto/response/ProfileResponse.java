package com.suki.server.module.identity.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 当前账号资料。
 */
@Schema(description = "当前账号资料")
public record ProfileResponse(
        @Schema(description = "用户 ID") long userId,
        @Schema(description = "登录账号") String username,
        @Schema(description = "显示昵称") String nickname,
        @Schema(description = "情侣空间 ID，未绑定时为 null") Long coupleId,
        @Schema(description = "情侣空间时区，未绑定时为 null", example = "Asia/Shanghai") String timeZone)
{
}