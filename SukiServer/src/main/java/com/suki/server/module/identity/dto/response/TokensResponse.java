package com.suki.server.module.identity.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 登录或刷新成功后的令牌。
 */
@Schema(description = "访问令牌与刷新令牌")
public record TokensResponse(
        @Schema(description = "JWT 访问令牌") String accessToken,
        @Schema(description = "刷新令牌") String refreshToken,
        @Schema(description = "访问令牌到期时间（UTC Unix 秒）") long accessExpiresAt,
        @Schema(description = "刷新令牌到期时间（UTC Unix 秒）") long refreshExpiresAt,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "App 登录时返回账号资料") ProfileResponse profile)
{
    public TokensResponse(String accessToken, String refreshToken, long accessExpiresAt, long refreshExpiresAt)
    {
        this(accessToken, refreshToken, accessExpiresAt, refreshExpiresAt, null);
    }

    public TokensResponse withProfile(ProfileResponse profile)
    {
        return new TokensResponse(accessToken, refreshToken, accessExpiresAt, refreshExpiresAt, profile);
    }
}
