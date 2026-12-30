package com.suki.server.framework.security;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.config.properties.JwtProperties;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 访问令牌签发与校验。
 */
@Component
@RequiredArgsConstructor
public class JwtService
{
    private final JwtProperties properties;

    private SecretKey signingKey;

    @PostConstruct
    void validateSecret()
    {
        String secret = properties.getJwtSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32)
        {
            throw new IllegalStateException("SUKI_JWT_SECRET 必须至少 32 字节");
        }
        signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    private SecretKey key()
    {
        if (signingKey == null)
        {
            validateSecret();
        }
        return signingKey;
    }

    public String issue(long userId, String sessionId, long expiresAt)
    {
        return Jwts.builder()
                .issuer(properties.getIssuer())
                .subject(Long.toString(userId))
                .claim("sid", sessionId)
                .claim("typ", "access")
                .expiration(Date.from(Instant.ofEpochSecond(expiresAt)))
                .signWith(key(), Jwts.SIG.HS256)
                .compact();
    }

    public AccessClaims parse(String token)
    {
        try
        {
            Claims claims = Jwts.parser()
                    .verifyWith(key())
                    .requireIssuer(properties.getIssuer())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            String type = claims.get("typ", String.class);
            String sessionId = claims.get("sid", String.class);
            Date expiration = claims.getExpiration();
            if (!"access".equals(type) || sessionId == null || claims.getSubject() == null || expiration == null)
            {
                throw accessInvalid();
            }
            return new AccessClaims(Long.parseLong(claims.getSubject()), sessionId,
                    expiration.toInstant().getEpochSecond());
        }
        catch (JwtException | IllegalArgumentException error)
        {
            throw accessInvalid();
        }
    }

    private static ApiException accessInvalid()
    {
        return new ApiException(HttpStatus.UNAUTHORIZED, ApiErrorCode.ACCESS_INVALID, ApiMessages.ACCESS_INVALID);
    }

    public record AccessClaims(long userId, String sessionId, long expiresAt)
    {
    }
}