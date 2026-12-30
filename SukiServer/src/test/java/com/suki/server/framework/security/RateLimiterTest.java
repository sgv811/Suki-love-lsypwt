package com.suki.server.framework.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.suki.server.common.exception.ApiException;
import org.junit.jupiter.api.Test;

class RateLimiterTest
{
    @Test
    void rejectsRequestsOverLimit()
    {
        RateLimiter limiter = new RateLimiter();
        limiter.check("login-ip", "127.0.0.1", 2, 600);
        limiter.check("login-ip", "127.0.0.1", 2, 600);

        ApiException error = assertThrows(ApiException.class,
                () -> limiter.check("login-ip", "127.0.0.1", 2, 600));
        assertEquals("RATE_LIMITED", error.code());
    }

    @Test
    void keepsSubjectsIndependent()
    {
        RateLimiter limiter = new RateLimiter();
        limiter.check("login-ip", "127.0.0.1", 1, 600);
        assertThrows(ApiException.class, () -> limiter.check("login-ip", "127.0.0.1", 1, 600));
        assertDoesNotThrow(() -> limiter.check("login-ip", "127.0.0.2", 1, 600));
        assertDoesNotThrow(() -> limiter.check("login-account", "127.0.0.1", 1, 600));
    }
}