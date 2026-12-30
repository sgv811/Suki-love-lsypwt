package com.suki.server.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.suki.server.common.util.TimeSupport;
import com.suki.server.config.properties.JwtProperties;
import com.suki.server.common.exception.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtServiceTest
{
    private static final String SECRET = "suki-test-secret-0123456789-abcdefghijklmnopqrstuvwxyz";

    @Test
    void issuesAndParsesAccessToken()
    {
        JwtService jwt = new JwtService(properties(SECRET));
        String sessionId = UUID.randomUUID().toString();
        long expiresAt = TimeSupport.nowEpochSecond() + 60;

        String token = jwt.issue(7L, sessionId, expiresAt);
        JwtService.AccessClaims claims = jwt.parse(token);

        assertEquals(7L, claims.userId());
        assertEquals(sessionId, claims.sessionId());
        assertEquals(expiresAt, claims.expiresAt());
    }

    @Test
    void rejectsExpiredTamperedAndForeignTokens()
    {
        JwtService jwt = new JwtService(properties(SECRET));
        String expired = jwt.issue(7L, UUID.randomUUID().toString(), TimeSupport.nowEpochSecond() - 5);
        assertThrows(ApiException.class, () -> jwt.parse(expired));

        String valid = jwt.issue(7L, UUID.randomUUID().toString(), TimeSupport.nowEpochSecond() + 60);
        String tampered = valid.substring(0, valid.length() - 2) + "aa";
        assertThrows(ApiException.class, () -> jwt.parse(tampered));

        JwtService other = new JwtService(properties(
                "another-secret-0123456789-abcdefghijklmnopqrstuvwxyz"));
        assertThrows(ApiException.class, () -> other.parse(valid));
    }

    private static JwtProperties properties(String secret)
    {
        JwtProperties properties = new JwtProperties();
        properties.setJwtSecret(secret);
        properties.setIssuer("suki-app");
        return properties;
    }
}