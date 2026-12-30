package com.suki.server.framework.security;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.Hashing;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 刷新令牌格式、摘要与确定性派生。
 */
@Component
public class RefreshTokenCodec
{
    private static final Pattern TOKEN = Pattern.compile(
            "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.[A-Za-z0-9_-]{43}");

    public String newToken(String sessionId)
    {
        return sessionId + "." + Hashing.randomBase64Url(32);
    }

    public String newRotationKey()
    {
        return Hashing.randomBase64Url(32);
    }

    public String sessionId(String token)
    {
        if (token == null || !TOKEN.matcher(token).matches())
        {
            throw refreshInvalid();
        }
        return token.substring(0, 36);
    }

    public String derive(String sessionId, String rotationKey, UUID requestId, String oldRefresh)
    {
        byte[] key = Base64.getUrlDecoder().decode(rotationKey);
        String input = "refresh:" + requestId + ":" + oldRefresh;
        return sessionId + "." + Hashing.hmacSha256Base64Url(key, input);
    }

    public String hash(String token)
    {
        return Hashing.sha256Hex(token.getBytes(StandardCharsets.US_ASCII));
    }

    private static ApiException refreshInvalid()
    {
        return new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.REFRESH_INVALID, ApiMessages.REFRESH_EXPIRED);
    }
}