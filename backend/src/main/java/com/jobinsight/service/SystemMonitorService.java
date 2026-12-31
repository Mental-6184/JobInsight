package com.jobinsight.service;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.File;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 服务器与中间件实时健康及资源负载采集服务。
 * 零额外第三方依赖，同时兼容 Linux Docker 生产容器与 Windows 本地开发环境。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemMonitorService {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final Environment environment;

    @Value("${server.port:8080}")
    private int serverPort;

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public Map<String, Object> getServerMetrics() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("cpu", collectCpu());
        root.put("memory", collectMemory());
        root.put("disk", collectDisk());
        root.put("jvm", collectJvm());
        root.put("host", collectHost());
        root.put("mysql", collectMysql());
        root.put("redis", collectRedis());
        return root;
    }

    private Map<String, Object> collectCpu() {
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        int cores = osBean.getAvailableProcessors();
        double systemCpuPct = -1.0;
        double processCpuPct = -1.0;
        if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOs) {
            double sysLoad = sunOs.getCpuLoad();
            double procLoad = sunOs.getProcessCpuLoad();
            if (sysLoad >= 0) systemCpuPct = round1(sysLoad * 100.0);
            if (procLoad >= 0) processCpuPct = round1(procLoad * 100.0);
        }

        double[] loadAvg = readLoadAverage(osBean);

        Map<String, Object> cpu = new LinkedHashMap<>();
        cpu.put("cores", cores);
        cpu.put("systemUsagePct", systemCpuPct);
        cpu.put("processUsagePct", processCpuPct);
        cpu.put("loadAvg1m", loadAvg[0]);
        cpu.put("loadAvg5m", loadAvg[1]);
        cpu.put("loadAvg15m", loadAvg[2]);
        cpu.put("loadAvgSupported", loadAvg[0] >= 0);
        return cpu;
    }

    private double[] readLoadAverage(OperatingSystemMXBean osBean) {
        Path procLoadAvg = Path.of("/proc/loadavg");
        if (Files.isReadable(procLoadAvg)) {
            try {
                String content = Files.readString(procLoadAvg).trim();
                String[] parts = content.split("\\s+");
                if (parts.length >= 3) {
                    return new double[]{
                            round2(Double.parseDouble(parts[0])),
                            round2(Double.parseDouble(parts[1])),
                            round2(Double.parseDouble(parts[2]))
                    };
                }
            } catch (Exception ignored) {
                // fallback to MXBean
            }
        }
        double oneMin = osBean.getSystemLoadAverage();
        return new double[]{oneMin >= 0 ? round2(oneMin) : -1.0, -1.0, -1.0};
    }

    private Map<String, Object> collectMemory() {
        long totalBytes = -1L;
        long availableBytes = -1L;

        // Linux 容器优先读取 /proc/meminfo 的 MemAvailable，避免把可回收的 Buffers/Cached 误算为已用内存
        Path memInfoPath = Path.of("/proc/meminfo");
        if (Files.isReadable(memInfoPath)) {
            try {
                for (String line : Files.readAllLines(memInfoPath)) {
                    if (line.startsWith("MemTotal:")) {
                        totalBytes = parseProcMemKb(line) * 1024L;
                    } else if (line.startsWith("MemAvailable:")) {
                        availableBytes = parseProcMemKb(line) * 1024L;
                    }
                }
            } catch (Exception ignored) {
                // fallback to MXBean
            }
        }

        if (totalBytes <= 0 || availableBytes < 0) {
            OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
            if (osBean instanceof com.sun.management.OperatingSystemMXBean sunOs) {
                totalBytes = sunOs.getTotalMemorySize();
                availableBytes = sunOs.getFreeMemorySize();
            }
        }

        long usedBytes = (totalBytes > 0 && availableBytes >= 0) ? Math.max(0, totalBytes - availableBytes) : -1L;
        double usagePct = (totalBytes > 0 && usedBytes >= 0) ? round1(usedBytes * 100.0 / totalBytes) : -1.0;

        Map<String, Object> mem = new LinkedHashMap<>();
        mem.put("totalMb", totalBytes > 0 ? round1(totalBytes / 1048576.0) : -1.0);
        mem.put("usedMb", usedBytes >= 0 ? round1(usedBytes / 1048576.0) : -1.0);
        mem.put("freeMb", availableBytes >= 0 ? round1(availableBytes / 1048576.0) : -1.0);
        mem.put("usagePct", usagePct);
        return mem;
    }

    private long parseProcMemKb(String line) {
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2) return -1L;
        try {
            return Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private Map<String, Object> collectDisk() {
        File target = new File(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? System.getProperty("user.dir", ".")
                : "/");
        long total = target.getTotalSpace();
        long free = target.getFreeSpace();
        long usable = target.getUsableSpace();
        // 使用 total - free 与 Linux df 保持一致（不把 ext4 默认 5% root 保留块误算作已用空间）
        long used = Math.max(0, total - free);
        double pct = total > 0 ? round1(used * 100.0 / total) : -1.0;

        Map<String, Object> disk = new LinkedHashMap<>();
        disk.put("mount", target.toPath().toAbsolutePath().getRoot() != null
                ? target.toPath().toAbsolutePath().getRoot().toString()
                : "/");
        disk.put("totalGb", total > 0 ? round2(total / 1073741824.0) : 0.0);
        disk.put("usedGb", total > 0 ? round2(used / 1073741824.0) : 0.0);
        disk.put("freeGb", total > 0 ? round2(usable / 1073741824.0) : 0.0);
        disk.put("usagePct", pct);
        return disk;
    }

    private Map<String, Object> collectJvm() {
        MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = memBean.getHeapMemoryUsage();
        MemoryUsage nonHeap = memBean.getNonHeapMemoryUsage();
        ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
        RuntimeMXBean rtBean = ManagementFactory.getRuntimeMXBean();

        long heapUsed = heap.getUsed();
        long heapMax = heap.getMax() > 0 ? heap.getMax() : heap.getCommitted();
        double heapPct = heapMax > 0 ? round1(heapUsed * 100.0 / heapMax) : 0.0;

        long gcCount = 0;
        long gcTimeMs = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (gc.getCollectionCount() > 0) gcCount += gc.getCollectionCount();
            if (gc.getCollectionTime() > 0) gcTimeMs += gc.getCollectionTime();
        }

        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("version", System.getProperty("java.version", "unknown"));
        jvm.put("vendor", System.getProperty("java.vendor", "unknown"));
        jvm.put("name", rtBean.getVmName());
        jvm.put("heapUsedMb", round1(heapUsed / 1048576.0));
        jvm.put("heapCommittedMb", round1(heap.getCommitted() / 1048576.0));
        jvm.put("heapMaxMb", round1(heapMax / 1048576.0));
        jvm.put("heapUsagePct", heapPct);
        jvm.put("nonHeapUsedMb", round1(nonHeap.getUsed() / 1048576.0));
        jvm.put("threadCount", threadBean.getThreadCount());
        jvm.put("peakThreadCount", threadBean.getPeakThreadCount());
        jvm.put("daemonThreadCount", threadBean.getDaemonThreadCount());
        jvm.put("gcCount", gcCount);
        jvm.put("gcTimeMs", gcTimeMs);
        jvm.put("uptimeSeconds", rtBean.getUptime() / 1000L);
        jvm.put("startTime", LocalDateTime.ofInstant(
                Instant.ofEpochMilli(rtBean.getStartTime()), ZoneId.systemDefault()).format(DT_FMT));
        return jvm;
    }

    private Map<String, Object> collectHost() {
        String hostname = "unknown";
        try {
            hostname = InetAddress.getLocalHost().getHostName();
        } catch (Exception ignored) {}

        String[] profiles = environment.getActiveProfiles();
        String activeProfile = profiles.length > 0 ? String.join(",", profiles) : "default";

        Map<String, Object> host = new LinkedHashMap<>();
        host.put("hostname", hostname);
        host.put("osName", System.getProperty("os.name", "unknown"));
        host.put("osVersion", System.getProperty("os.version", ""));
        host.put("osArch", System.getProperty("os.arch", ""));
        host.put("activeProfile", activeProfile);
        host.put("serverPort", serverPort);
        host.put("serverTime", LocalDateTime.now().format(DT_FMT));
        host.put("timezone", TimeZone.getDefault().getID());
        return host;
    }

    private Map<String, Object> collectMysql() {
        Map<String, Object> m = new LinkedHashMap<>();
        long start = System.nanoTime();
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            long latencyMs = Math.max(0L, Math.round((System.nanoTime() - start) / 1_000_000.0));
            m.put("status", Integer.valueOf(1).equals(one) ? "UP" : "DOWN");
            m.put("latencyMs", latencyMs);

            String version = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
            m.put("version", version != null ? version : "");

            Double dbSizeMb = jdbcTemplate.queryForObject(
                    "SELECT ROUND(COALESCE(SUM(data_length + index_length), 0) / 1024 / 1024, 2) " +
                            "FROM information_schema.TABLES WHERE table_schema = DATABASE()",
                    Double.class);
            m.put("dbSizeMb", dbSizeMb != null ? dbSizeMb : 0.0);

            Integer tableCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.TABLES WHERE table_schema = DATABASE()",
                    Integer.class);
            m.put("tableCount", tableCount != null ? tableCount : 0);
        } catch (Exception ex) {
            m.put("status", "DOWN");
            m.put("latencyMs", -1L);
            m.put("dbSizeMb", 0.0);
            m.put("tableCount", 0);
        }

        if (dataSource instanceof HikariDataSource hikari) {
            HikariPoolMXBean pool = hikari.getHikariPoolMXBean();
            m.put("poolMax", hikari.getMaximumPoolSize());
            if (pool != null) {
                m.put("poolActive", pool.getActiveConnections());
                m.put("poolIdle", pool.getIdleConnections());
                m.put("poolTotal", pool.getTotalConnections());
                m.put("poolAwaiting", pool.getThreadsAwaitingConnection());
            } else {
                m.put("poolActive", 0);
                m.put("poolIdle", 0);
                m.put("poolTotal", 0);
                m.put("poolAwaiting", 0);
            }
        }
        return m;
    }

    private Map<String, Object> collectRedis() {
        Map<String, Object> m = new LinkedHashMap<>();
        long start = System.nanoTime();
        try {
            if (stringRedisTemplate.getConnectionFactory() == null) {
                m.put("status", "DOWN");
                return m;
            }
            try (RedisConnection conn = stringRedisTemplate.getConnectionFactory().getConnection()) {
                String pong = conn.ping();
                long latencyMs = Math.max(0L, Math.round((System.nanoTime() - start) / 1_000_000.0));
                m.put("status", "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN");
                m.put("latencyMs", latencyMs);

                Long dbSize = conn.serverCommands().dbSize();
                m.put("totalKeys", dbSize != null ? dbSize : 0L);

                Properties info = conn.serverCommands().info();
                if (info != null) {
                    m.put("version", info.getProperty("redis_version", ""));
                    m.put("usedMemoryHuman", info.getProperty("used_memory_human", ""));
                    m.put("connectedClients", parseLong(info.getProperty("connected_clients"), 0L));
                    m.put("uptimeDays", parseLong(info.getProperty("uptime_in_days"), 0L));
                    m.put("opsPerSec", parseLong(info.getProperty("instantaneous_ops_per_sec"), 0L));
                }
            }
        } catch (Exception ex) {
            m.put("status", "DOWN");
            m.put("latencyMs", -1L);
            m.put("totalKeys", 0L);
        }
        return m;
    }

    private long parseLong(String raw, long fallback) {
        if (raw == null) return fallback;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
