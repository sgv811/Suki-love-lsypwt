package com.suki.server.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.suki.server.common.exception.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RefreshTokenCodecTest
{
    private final RefreshTokenCodec codec = new RefreshTokenCodec();

    @Test
    void createsTokenWithSessionIdPrefix()
    {
        String sessionId = UUID.randomUUID().toString();
        String token = codec.newToken(sessionId);
        assertEquals(sessionId, codec.sessionId(token));
        assertEquals(36 + 1 + 43, token.length());
    }

    @Test
    void derivesDeterministicallyForSameRequestId()
    {
        String sessionId = UUID.randomUUID().toString();
        String rotationKey = codec.newRotationKey();
        String oldRefresh = codec.newToken(sessionId);
        UUID requestId = UUID.randomUUID();

        String first = codec.derive(sessionId, rotationKey, requestId, oldRefresh);
        String second = codec.derive(sessionId, rotationKey, requestId, oldRefresh);
        assertEquals(first, second);
        assertNotEquals(first, codec.derive(sessionId, rotationKey, UUID.randomUUID(), oldRefresh));
    }

    @Test
    void rejectsMalformedRefreshTokens()
    {
        ApiException error = assertThrows(ApiException.class, () -> codec.sessionId("broken"));
        assertEquals("REFRESH_INVALID", error.code());
    }
}