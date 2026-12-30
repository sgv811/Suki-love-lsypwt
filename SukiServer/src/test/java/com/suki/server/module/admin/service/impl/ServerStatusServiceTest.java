package com.suki.server.module.admin.service.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ServerStatusServiceTest
{
    @Test
    void sharesRecentSamplesAndReportsLivePoolCapacity() throws Exception
    {
        var config = new HikariConfig();
        config.setJdbcUrl("jdbc:h2:mem:status_metrics");
        config.setMaximumPoolSize(3);
        var probes = new AtomicInteger();
        try (var source = new HikariDataSource(config); var connection = source.getConnection())
        {
            var service = new ServerStatusService(() -> probes.incrementAndGet() == 1, source);
            var snapshot = service.snapshot();
            assertSame(snapshot, service.snapshot());
            assertEquals(1, probes.get());
            assertTrue(snapshot.database().reachable());
            assertEquals(1, snapshot.database().pool().active());
            assertEquals(3, snapshot.database().pool().max());
            assertTrue(snapshot.host().processors() > 0);
            assertTrue(snapshot.jvm().heap().usedBytes() >= 0);

            var failed = new ServerStatusService(() -> false, source).snapshot();
            assertFalse(failed.database().reachable());
            assertNotNull(failed.sampledAt());
        }
    }
}
