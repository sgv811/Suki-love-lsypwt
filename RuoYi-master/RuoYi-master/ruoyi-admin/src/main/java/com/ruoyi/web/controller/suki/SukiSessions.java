package com.ruoyi.web.controller.suki;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class SukiSessions
{
    private static final String KEY_PREFIX = "suki:v1:";
    private static final int RETRY_SECONDS = 60;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private static final Pattern TOKEN = Pattern.compile(
            "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.[A-Za-z0-9_-]{43}");

    private static final DefaultRedisScript<Long> CREATE = script("""
            redis.call('HSET', KEYS[1], 'user', ARGV[1], 'access', ARGV[2], 'refresh', ARGV[3],
              'accessUntil', ARGV[4], 'refreshUntil', ARGV[5], 'rotationKey', ARGV[7])
            redis.call('EXPIRE', KEYS[1], ARGV[6])
            return 1
            """);

    // Identical request IDs can recover a lost response, without storing either raw token in Redis.
    private static final DefaultRedisScript<List> ROTATE = new DefaultRedisScript<>("""
            local values = redis.call('HMGET', KEYS[1], 'refresh', 'previous', 'requestId', 'retryUntil',
              'accessUntil', 'refreshUntil')
            if not values[1] then return {'invalid'} end
            if values[1] ~= ARGV[1] then
              if values[2] ~= ARGV[1] then return {'invalid'} end
              if tonumber(values[4]) < tonumber(ARGV[5]) then
                redis.call('DEL', KEYS[1])
                return {'invalid'}
              end
              if values[3] ~= ARGV[2] then return {'conflict'} end
              return {'ok', values[5], values[6]}
            end
            redis.call('HSET', KEYS[1], 'previous', ARGV[1], 'requestId', ARGV[2], 'access', ARGV[3],
              'refresh', ARGV[4], 'retryUntil', ARGV[6], 'accessUntil', ARGV[7], 'refreshUntil', ARGV[8])
            redis.call('EXPIRE', KEYS[1], ARGV[9])
            return {'ok', ARGV[7], ARGV[8]}
            """, List.class);

    private static final DefaultRedisScript<Long> LOGOUT = script("""
            local tokens = redis.call('HMGET', KEYS[1], 'access', 'refresh', 'previous')
            if tokens[1] == ARGV[1] or (ARGV[2] ~= '' and (tokens[2] == ARGV[2] or tokens[3] == ARGV[2])) then
              return redis.call('DEL', KEYS[1])
            end
            return 0
            """);

    private static final DefaultRedisScript<Long> RATE_LIMIT = script("""
            local attempts = redis.call('INCR', KEYS[1])
            if attempts == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return attempts
            """);

    private final StringRedisTemplate redis;
    private final long accessSeconds;
    private final long refreshSeconds;

    public SukiSessions(StringRedisTemplate redis, @Value("${suki.app.access-seconds:3600}") long accessSeconds,
            @Value("${suki.app.refresh-seconds:2592000}") long refreshSeconds)
    {
        if (accessSeconds <= 0 || refreshSeconds <= accessSeconds)
        {
            throw new IllegalArgumentException("Suki token lifetimes are invalid");
        }
        this.redis = redis;
        this.accessSeconds = accessSeconds;
        this.refreshSeconds = refreshSeconds;
    }

    Tokens create(long userId)
    {
        String id = UUID.randomUUID().toString();
        String access = newToken(id);
        String refresh = newToken(id);
        long now = Instant.now().getEpochSecond();
        long accessUntil = now + accessSeconds;
        long refreshUntil = now + refreshSeconds;
        redis.execute(CREATE, List.of(key(id)), Long.toString(userId), hash(access), hash(refresh),
                Long.toString(accessUntil), Long.toString(refreshUntil), Long.toString(refreshSeconds), randomSecret());
        return new Tokens(access, refresh, accessUntil, refreshUntil);
    }

    Tokens refresh(String refresh, UUID requestId)
    {
        String id = tokenId(refresh, "REFRESH_INVALID");
        Object rotationKey = redis.opsForHash().get(key(id), "rotationKey");
        if (rotationKey == null) throw invalid("REFRESH_INVALID");
        String access = rotatedToken(id, rotationKey.toString(), refresh, requestId, "access");
        String nextRefresh = rotatedToken(id, rotationKey.toString(), refresh, requestId, "refresh");
        long now = Instant.now().getEpochSecond();
        List<?> result = redis.execute(ROTATE, List.of(key(id)), hash(refresh), requestId.toString(),
                hash(access), hash(nextRefresh), Long.toString(now), Long.toString(now + RETRY_SECONDS),
                Long.toString(now + accessSeconds), Long.toString(now + refreshSeconds), Long.toString(refreshSeconds));
        if (result == null || result.isEmpty()) throw new IllegalStateException("Missing Redis rotation result");
        if ("conflict".equals(result.get(0)))
        {
            throw new SukiApiException(HttpStatus.CONFLICT, "REFRESH_ALREADY_ROTATED", "刷新已由另一请求完成");
        }
        if (!"ok".equals(result.get(0))) throw invalid("REFRESH_INVALID");
        return new Tokens(access, nextRefresh, Long.parseLong(result.get(1).toString()),
                Long.parseLong(result.get(2).toString()));
    }

    long userId(String authorization)
    {
        String access = bearer(authorization);
        String id = tokenId(access, "ACCESS_INVALID");
        List<Object> session = redis.opsForHash().multiGet(key(id), List.of("user", "access", "accessUntil"));
        if (session == null || session.get(0) == null || !hash(access).equals(session.get(1))
                || Long.parseLong(session.get(2).toString()) <= Instant.now().getEpochSecond())
        {
            throw invalid("ACCESS_INVALID");
        }
        return Long.parseLong(session.get(0).toString());
    }

    void logout(String authorization, String refresh)
    {
        String access = bearer(authorization);
        if ((access == null || !TOKEN.matcher(access).matches()) && (refresh == null || !TOKEN.matcher(refresh).matches()))
        {
            throw invalid("ACCESS_INVALID");
        }
        if (refresh != null)
        {
            String id = tokenId(refresh, "REFRESH_INVALID");
            redis.execute(LOGOUT, List.of(key(id)), "", hash(refresh));
        }
        else
        {
            String id = tokenId(access, "ACCESS_INVALID");
            redis.execute(LOGOUT, List.of(key(id)), hash(access), "");
        }
    }

    public void revokeUser(long userId)
    {
        Set<String> keys = redis.keys(KEY_PREFIX + "session:*");
        if (keys == null || keys.isEmpty()) return;
        for (String sessionKey : keys)
        {
            Object owner = redis.opsForHash().get(sessionKey, "user");
            if (owner != null && Long.toString(userId).equals(owner.toString())) redis.delete(sessionKey);
        }
    }

    void limit(String action, String subject, int maximum, int seconds)
    {
        Long count = redis.execute(RATE_LIMIT, List.of(KEY_PREFIX + "limit:" + action + ":" + hash(subject)),
                Integer.toString(seconds));
        if (count != null && count > maximum)
        {
            throw new SukiApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "尝试次数过多，请稍后再试");
        }
    }

    private static String bearer(String authorization)
    {
        return authorization != null && authorization.startsWith("Bearer ") ? authorization.substring(7) : null;
    }

    private static String tokenId(String token, String errorCode)
    {
        if (token == null || !TOKEN.matcher(token).matches()) throw invalid(errorCode);
        return token.substring(0, 36);
    }

    private static SukiApiException invalid(String code)
    {
        return new SukiApiException(HttpStatus.UNAUTHORIZED, code,
                "REFRESH_INVALID".equals(code) ? "登录会话已失效" : "访问令牌无效或已过期");
    }

    private static DefaultRedisScript<Long> script(String source)
    {
        return new DefaultRedisScript<>(source, Long.class);
    }

    private static String key(String id)
    {
        return KEY_PREFIX + "session:" + id;
    }

    private static String newToken(String id)
    {
        return id + "." + randomSecret();
    }

    private static String randomSecret()
    {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return BASE64.encodeToString(bytes);
    }

    private static String rotatedToken(String id, String rotationKey, String refresh, UUID requestId, String type)
    {
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Base64.getUrlDecoder().decode(rotationKey), "HmacSHA256"));
            byte[] input = (type + ":" + requestId + ":" + refresh).getBytes(StandardCharsets.US_ASCII);
            return id + "." + BASE64.encodeToString(mac.doFinal(input));
        }
        catch (GeneralSecurityException error)
        {
            throw new IllegalStateException("HMAC unavailable", error);
        }
    }

    private static String hash(String input)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8)));
        }
        catch (GeneralSecurityException error)
        {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    public record Tokens(String accessToken, String refreshToken, long accessExpiresAt, long refreshExpiresAt) {}
}
