package com.suki.server.framework.security;

import com.suki.server.common.constant.ApiMessages;
import com.suki.server.common.util.Hashing;
import com.suki.server.common.util.TimeSupport;
import com.suki.server.common.exception.ApiErrorCode;
import com.suki.server.common.exception.ApiException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 进程内固定窗口限流。当前按单实例部署设计，多实例时限额按实例数放大。
 */
@Component
public class RateLimiter
{
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public void check(String action, String subject, int maximum, long seconds)
    {
        long now = TimeSupport.nowEpochSecond();
        String key = action + ":" + Hashing.sha256Hex(subject == null ? "" : subject);
        Window window = windows.compute(key, (ignored, previous) ->
                previous == null || previous.resetAt() <= now
                        ? new Window(now + seconds, 1)
                        : new Window(previous.resetAt(), previous.count() + 1));
        if (window.count() > maximum)
        {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ApiErrorCode.RATE_LIMITED, ApiMessages.RATE_LIMITED);
        }
    }

    public void cleanup()
    {
        long now = TimeSupport.nowEpochSecond();
        windows.entrySet().removeIf(entry -> entry.getValue().resetAt() <= now);
    }

    private record Window(long resetAt, int count)
    {
    }
}