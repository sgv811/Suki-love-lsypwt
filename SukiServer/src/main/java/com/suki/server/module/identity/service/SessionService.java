package com.suki.server.module.identity.service;

import com.suki.server.module.identity.dto.response.TokensResponse;
import java.util.UUID;

/**
 * JWT 会话创建、刷新轮换、重放与吊销。
 */
public interface SessionService
{
    TokensResponse create(long userId, SessionPurpose purpose);

    TokensResponse rotate(String refresh, UUID requestId, SessionPurpose purpose);

    default long userId(String authorization)
    {
        return userId(authorization, SessionPurpose.APP);
    }

    long userId(String authorization, SessionPurpose purpose);

    void logout(String authorization, String refresh, SessionPurpose purpose);

    int deleteExpired(long beforeEpochSecond);
}