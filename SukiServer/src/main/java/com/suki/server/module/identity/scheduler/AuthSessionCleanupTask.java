package com.suki.server.module.identity.scheduler;

import com.suki.server.common.util.TimeSupport;
import com.suki.server.module.identity.service.SessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每小时删除过期或长期已吊销的认证会话。
 */
@Component
@RequiredArgsConstructor
public class AuthSessionCleanupTask
{
    private static final long RETENTION_SECONDS = 7L * 24 * 60 * 60;

    private final SessionService sessions;

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 3_600_000)
    public void deleteExpired()
    {
        sessions.deleteExpired(TimeSupport.nowEpochSecond() - RETENTION_SECONDS);
    }
}