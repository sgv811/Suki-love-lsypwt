package com.suki.server.module.identity.service.impl;

import com.suki.server.module.identity.service.SessionPurpose;
import com.suki.server.module.identity.mapper.SukiUserMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.TimeSupport;
import com.suki.server.config.properties.JwtProperties;
import com.suki.server.module.identity.dto.response.TokensResponse;
import com.suki.server.module.identity.entity.SukiAuthSession;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import com.suki.server.module.identity.mapper.SukiAuthSessionMapper;
import com.suki.server.module.identity.service.SessionService;
import com.suki.server.framework.security.JwtService;
import com.suki.server.framework.security.RefreshTokenCodec;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * JWT 会话创建、刷新轮换、重放与吊销。
 */
@Service
@RequiredArgsConstructor
public class SessionServiceImpl implements SessionService
{
    private final SukiAuthSessionMapper mapper;
    private final SukiUserMapper users;
    private final JwtService jwtService;
    private final JwtProperties properties;
    private final RefreshTokenCodec codec;

    @Transactional
    public TokensResponse create(long userId, SessionPurpose purpose)
    {
        long now = TimeSupport.nowEpochSecond();
        String sessionId = UUID.randomUUID().toString();
        String refresh = codec.newToken(sessionId);
        long accessUntil = now + properties.getAccessSeconds();
        long refreshUntil = now + refreshLifetime(purpose);

        SukiAuthSession session = new SukiAuthSession();
        session.setSessionId(sessionId);
        session.setUserId(userId);
        session.setPurpose(purpose.name());
        session.setRefreshHash(codec.hash(refresh));
        session.setRotationKey(codec.newRotationKey());
        session.setAccessExpiresAt(accessUntil);
        session.setRefreshExpiresAt(refreshUntil);
        session.setRevoked(0);
        mapper.insert(session);

        String access = jwtService.issue(userId, sessionId, accessUntil);
        return new TokensResponse(access, refresh, accessUntil, refreshUntil);
    }

    /**
     * 过期或重放窗口外会先吊销会话再抛错，因此 ApiException 不触发回滚，保证吊销落库。
     */
    @Transactional(noRollbackFor = ApiException.class)
    public TokensResponse rotate(String refresh, UUID requestId, SessionPurpose purpose)
    {
        String sessionId = codec.sessionId(refresh);
        SukiAuthSession session = mapper.selectOne(new LambdaQueryWrapper<SukiAuthSession>()
                .eq(SukiAuthSession::getSessionId, sessionId)
                .last("FOR UPDATE"));
        long now = TimeSupport.nowEpochSecond();
        if (!allowed(session, purpose) || session.getRevoked() == null || session.getRevoked() != 0)
        {
            throw refreshInvalid();
        }

        String presentedHash = codec.hash(refresh);
        if (presentedHash.equals(session.getRefreshHash()))
        {
            if (session.getRefreshExpiresAt() <= now)
            {
                revoke(sessionId);
                throw refreshInvalid();
            }
            String nextRefresh = codec.derive(sessionId, session.getRotationKey(), requestId, refresh);
            long accessUntil = now + properties.getAccessSeconds();
            long refreshUntil = now + refreshLifetime(purpose);
            int updated = mapper.update(null, new LambdaUpdateWrapper<SukiAuthSession>()
                    .eq(SukiAuthSession::getSessionId, sessionId)
                    .eq(SukiAuthSession::getRefreshHash, presentedHash)
                    .eq(SukiAuthSession::getRevoked, 0)
                    .set(SukiAuthSession::getPreviousRefreshHash, presentedHash)
                    .set(SukiAuthSession::getRefreshHash, codec.hash(nextRefresh))
                    .set(SukiAuthSession::getRotationRequestId, requestId.toString())
                    .set(SukiAuthSession::getRotationUntil, now + properties.getRefreshReplaySeconds())
                    .set(SukiAuthSession::getAccessExpiresAt, accessUntil)
                    .set(SukiAuthSession::getRefreshExpiresAt, refreshUntil)
                    .setSql("last_used_at = UTC_TIMESTAMP(6)"));
            if (updated == 0)
            {
                throw refreshInvalid();
            }
            String access = jwtService.issue(session.getUserId(), sessionId, accessUntil);
            return new TokensResponse(access, nextRefresh, accessUntil, refreshUntil);
        }

        if (session.getPreviousRefreshHash() != null && presentedHash.equals(session.getPreviousRefreshHash()))
        {
            if (session.getRotationUntil() == null || session.getRotationUntil() < now)
            {
                revoke(sessionId);
                throw refreshInvalid();
            }
            if (!requestId.toString().equals(session.getRotationRequestId()))
            {
                throw new ApiException(HttpStatus.CONFLICT, ApiErrorCode.REFRESH_ALREADY_ROTATED,
                        ApiMessages.REFRESH_CONFLICT);
            }
            String nextRefresh = codec.derive(sessionId, session.getRotationKey(), requestId, refresh);
            String access = jwtService.issue(session.getUserId(), sessionId, session.getAccessExpiresAt());
            return new TokensResponse(access, nextRefresh, session.getAccessExpiresAt(), session.getRefreshExpiresAt());
        }

        throw refreshInvalid();
    }

    public long userId(String authorization, SessionPurpose purpose)
    {
        String access = bearer(authorization);
        if (access == null)
        {
            throw accessInvalid();
        }
        JwtService.AccessClaims claims = jwtService.parse(access);
        SukiAuthSession session = mapper.selectById(claims.sessionId());
        long now = TimeSupport.nowEpochSecond();
        if (!allowed(session, purpose) || session.getRevoked() == null || session.getRevoked() != 0
                || session.getRefreshExpiresAt() == null || session.getRefreshExpiresAt() <= now
                || session.getUserId() == null || session.getUserId() != claims.userId())
        {
            throw accessInvalid();
        }
        return claims.userId();
    }

    @Transactional
    public void logout(String authorization, String refresh, SessionPurpose purpose)
    {
        if (refresh != null)
        {
            String sessionId = codec.sessionId(refresh);
            SukiAuthSession session = mapper.selectById(sessionId);
            if (session != null && purpose.name().equals(session.getPurpose()))
            {
                String hash = codec.hash(refresh);
                if (hash.equals(session.getRefreshHash()) || hash.equals(session.getPreviousRefreshHash()))
                {
                    revoke(sessionId);
                }
            }
            return;
        }
        String access = bearer(authorization);
        if (access == null)
        {
            throw accessInvalid();
        }
        JwtService.AccessClaims claims = jwtService.parse(access);
        SukiAuthSession session = mapper.selectById(claims.sessionId());
        if (session != null && purpose.name().equals(session.getPurpose()))
        {
            revoke(claims.sessionId());
        }
    }

    @Transactional
    public int deleteExpired(long beforeEpochSecond)
    {
        LocalDateTime revokedBefore = LocalDateTime.now(ZoneOffset.UTC).minusDays(7);
        return mapper.delete(new LambdaQueryWrapper<SukiAuthSession>()
                .lt(SukiAuthSession::getRefreshExpiresAt, beforeEpochSecond)
                .or(w -> w.eq(SukiAuthSession::getRevoked, 1)
                        .lt(SukiAuthSession::getLastUsedAt, revokedBefore))
                .last("LIMIT 1000"));
    }

    private boolean allowed(SukiAuthSession session, SessionPurpose purpose)
    {
        if (session == null || !purpose.name().equals(session.getPurpose())) return false;
        if (purpose == SessionPurpose.APP) return true;
        var user = users.selectById(session.getUserId());
        return user != null && Integer.valueOf(1).equals(user.getStatus()) && "ADMIN".equals(user.getRole());
    }

    private long refreshLifetime(SessionPurpose purpose)
    {
        return purpose == SessionPurpose.ADMIN ? properties.getAdminRefreshSeconds() : properties.getRefreshSeconds();
    }

    private void revoke(String sessionId)
    {
        mapper.update(null, new LambdaUpdateWrapper<SukiAuthSession>()
                .eq(SukiAuthSession::getSessionId, sessionId)
                .eq(SukiAuthSession::getRevoked, 0)
                .set(SukiAuthSession::getRevoked, 1)
                .setSql("last_used_at = UTC_TIMESTAMP(6)"));
    }

    private static String bearer(String authorization)
    {
        return authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring(7) : null;
    }

    private static ApiException accessInvalid()
    {
        return new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.ACCESS_INVALID, ApiMessages.ACCESS_INVALID);
    }

    private static ApiException refreshInvalid()
    {
        return new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.REFRESH_INVALID, ApiMessages.REFRESH_EXPIRED);
    }
}
