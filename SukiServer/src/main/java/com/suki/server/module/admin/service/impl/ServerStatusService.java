package com.suki.server.module.admin.service.impl;

import com.suki.server.module.health.service.HealthService;
import com.sun.management.OperatingSystemMXBean;
import com.zaxxer.hikari.HikariDataSource;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ServerStatusService
{
    private static final long SAMPLE_INTERVAL = TimeUnit.SECONDS.toNanos(5);
    private final HealthService health;
    private final DataSource dataSource;
    private Snapshot lastSample;
    private long sampledAtNanos;

    public synchronized Snapshot snapshot()
    {
        long now = System.nanoTime();
        if (lastSample != null && now - sampledAtNanos < SAMPLE_INTERVAL) return lastSample;

        var os = ManagementFactory.getOperatingSystemMXBean();
        var extended = os instanceof OperatingSystemMXBean bean ? bean : null;
        var runtime = ManagementFactory.getRuntimeMXBean();
        var threads = ManagementFactory.getThreadMXBean();
        var memory = ManagementFactory.getMemoryMXBean();
        var heap = memory.getHeapMemoryUsage();
        var host = new Host(os.getName(), os.getVersion(), os.getArch(), os.getAvailableProcessors(),
                percent(extended == null ? -1 : extended.getCpuLoad()), available(os.getSystemLoadAverage()),
                extended == null ? null : capacity(extended.getTotalMemorySize(), extended.getFreeMemorySize()),
                applicationDisk());
        var jvm = new Jvm(System.getProperty("java.version"), Instant.ofEpochMilli(runtime.getStartTime()),
                runtime.getUptime(), percent(extended == null ? -1 : extended.getProcessCpuLoad()),
                new Capacity(heap.getUsed(), heap.getMax() > 0 ? heap.getMax() : null), heap.getCommitted(),
                memory.getNonHeapMemoryUsage().getUsed(), threads.getThreadCount(), threads.getPeakThreadCount());

        long probeStart = System.nanoTime();
        boolean reachable = health.databaseReachable();
        long probeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - probeStart);
        lastSample = new Snapshot(Instant.now(), host, jvm, new Database(reachable, probeMs, pool()));
        sampledAtNanos = System.nanoTime();
        return lastSample;
    }

    private Pool pool()
    {
        if (!(dataSource instanceof HikariDataSource hikari)) return null;
        var pool = hikari.getHikariPoolMXBean();
        return pool == null ? null : new Pool(pool.getActiveConnections(), pool.getIdleConnections(),
                pool.getTotalConnections(), hikari.getMaximumPoolSize(), pool.getThreadsAwaitingConnection());
    }

    private static Capacity applicationDisk()
    {
        File directory = new File(".").getAbsoluteFile();
        return capacity(directory.getTotalSpace(), directory.getFreeSpace());
    }

    private static Capacity capacity(long total, long free)
    {
        return total > 0 && free >= 0 && free <= total ? new Capacity(total - free, total) : null;
    }

    private static Double percent(double fraction)
    {
        return fraction >= 0 && fraction <= 1 ? fraction * 100 : null;
    }

    private static Double available(double value)
    {
        return Double.isFinite(value) && value >= 0 ? value : null;
    }

    public record Snapshot(Instant sampledAt, Host host, Jvm jvm, Database database) {}
    public record Host(String os, String osVersion, String architecture, int processors, Double cpuPercent,
                       Double loadAverage, Capacity memory, Capacity disk) {}
    public record Capacity(long usedBytes, Long totalBytes) {}
    public record Jvm(String javaVersion, Instant startedAt, long uptimeMs, Double cpuPercent, Capacity heap,
                      long heapCommittedBytes, long nonHeapUsedBytes, int threads, int peakThreads) {}
    public record Database(boolean reachable, long probeMs, Pool pool) {}
    public record Pool(int active, int idle, int total, int max, int waiting) {}
}
