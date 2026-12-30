package com.suki.server.framework.security.task;

import com.suki.server.framework.security.RateLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定期清理已过期的限流窗口，避免内存持续增长。
 */
@Component
@RequiredArgsConstructor
public class RateLimitCleanupTask
{
    private final RateLimiter rateLimiter;

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void cleanup()
    {
        rateLimiter.cleanup();
    }
}