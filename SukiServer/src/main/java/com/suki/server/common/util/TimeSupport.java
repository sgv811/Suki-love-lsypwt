package com.suki.server.common.util;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 数据库 DATETIME 列表示 UTC 时间，读取后统一转换为 Instant。
 */
public final class TimeSupport
{
    private TimeSupport()
    {
    }

    public static Instant toInstant(LocalDateTime utc)
    {
        return utc == null ? null : utc.toInstant(ZoneOffset.UTC);
    }

    public static long nowEpochSecond()
    {
        return Instant.now().getEpochSecond();
    }
}