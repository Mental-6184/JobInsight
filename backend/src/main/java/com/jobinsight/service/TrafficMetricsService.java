package com.jobinsight.service;

import com.jobinsight.security.LoginUser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 实时访问量（PV/UV）、API 请求吞吐/耗时/错误率及用户注册统计服务。
 * - 使用 Redis Set 对当日 UV 去重（Redis 不可用时自动降级为有界内存集合）
 * - 每 15 秒及查询监控面板前自动将增量指标落盘至 MySQL sys_daily_traffic 表
 * - 维护最近 60 分钟的分钟级请求/耗时环形缓冲，供服务器实时负载图使用
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrafficMetricsService {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;

    private static final String UV_KEY_PREFIX = "traffic:uv:";
    private static final String PAGE_KEY_PREFIX = "traffic:pages:";
    private static final Duration METRIC_KEY_TTL = Duration.ofDays(35);
    private static final long ONLINE_WINDOW_MS = 15 * 60 * 1000L;
    private static final int MAX_FALLBACK_UV_KEYS = 50_000;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private static final Map<String, String> PAGE_LABELS = Map.ofEntries(
            Map.entry("/", "品牌首页"),
            Map.entry("/explore", "求职工作台"),
            Map.entry("/jobs", "岗位聚合"),
            Map.entry("/jobs/:id", "岗位详情"),
            Map.entry("/companies", "企业名录"),
            Map.entry("/interviews", "面经真题"),
            Map.entry("/community", "动态广场"),
            Map.entry("/community/chat", "消息通讯录"),
            Map.entry("/analysis", "就业趋势"),
            Map.entry("/map", "热力地图"),
            Map.entry("/offers", "薪酬对比"),
            Map.entry("/calendar", "截止日历"),
            Map.entry("/ai", "AI 助手"),
            Map.entry("/resume", "简历工坊"),
            Map.entry("/screen", "全屏大屏"),
            Map.entry("/user", "个人中心"),
            Map.entry("/login", "登录页"),
            Map.entry("/register", "注册页")
    );

    private static final Map<String, String> ROLE_LABELS = Map.of(
            "ROLE_SUPER_ADMIN", "超级管理员",
            "ROLE_ADMIN", "系统管理员",
            "ROLE_OPERATOR", "运营专员",
            "ROLE_PROMOTER", "推广员",
            "ROLE_USER", "普通用户"
    );

    private static final class DailyBucket {
        final LocalDate date;
        final AtomicLong pendingPv = new AtomicLong();
        final AtomicLong pendingApiRequests = new AtomicLong();
        final AtomicLong pendingApiErrors = new AtomicLong();
        final AtomicLong pendingLatencyMs = new AtomicLong();
        final Set<String> fallbackUv = ConcurrentHashMap.newKeySet();
        final ConcurrentHashMap<String, AtomicLong> fallbackPages = new ConcurrentHashMap<>();

        DailyBucket(LocalDate date) {
            this.date = date;
        }
    }

    private static final class MinuteSlot {
        volatile long epochMinute = -1L;
        final AtomicLong requests = new AtomicLong();
        final AtomicLong errors = new AtomicLong();
        final AtomicLong totalLatencyMs = new AtomicLong();
    }

    private final AtomicReference<DailyBucket> currentBucket = new AtomicReference<>(new DailyBucket(LocalDate.now()));
    private final MinuteSlot[] minuteRing = createMinuteRing();
    private final ConcurrentHashMap<Long, Long> onlineUsers = new ConcurrentHashMap<>();
    private final AtomicIntegerArray lastSecondCounts = new AtomicIntegerArray(60);
    private volatile long lastSecondEpoch = -1L;

    private static MinuteSlot[] createMinuteRing() {
        MinuteSlot[] arr = new MinuteSlot[60];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = new MinuteSlot();
        }
        return arr;
    }

    private DailyBucket bucketForToday() {
        LocalDate today = LocalDate.now();
        DailyBucket existing = currentBucket.get();
        if (existing.date.equals(today)) {
            return existing;
        }
        DailyBucket next = new DailyBucket(today);
        if (currentBucket.compareAndSet(existing, next)) {
            flushBucket(existing);
            return next;
        }
        return currentBucket.get();
    }

    public void recordApiRequest(HttpServletRequest request, int httpStatus, long latencyMs, Long userId) {
        DailyBucket bucket = bucketForToday();
        long safeLatency = Math.max(0L, Math.min(latencyMs, 300_000L));
        bucket.pendingApiRequests.incrementAndGet();
        bucket.pendingLatencyMs.addAndGet(safeLatency);
        if (httpStatus >= 500) {
            bucket.pendingApiErrors.incrementAndGet();
        }

        // 记录分钟级环形桶
        long nowMs = System.currentTimeMillis();
        long epochMin = nowMs / 60_000L;
        int slotIdx = (int) Math.floorMod(epochMin, minuteRing.length);
        MinuteSlot slot = minuteRing[slotIdx];
        if (slot.epochMinute != epochMin) {
            synchronized (slot) {
                if (slot.epochMinute != epochMin) {
                    slot.epochMinute = epochMin;
                    slot.requests.set(0);
                    slot.errors.set(0);
                    slot.totalLatencyMs.set(0);
                }
            }
        }
        slot.requests.incrementAndGet();
        if (httpStatus >= 500) {
            slot.errors.incrementAndGet();
        }
        slot.totalLatencyMs.addAndGet(safeLatency);

        // 记录秒级滑窗用于估算实时 QPS
        long epochSec = nowMs / 1000L;
        synchronized (lastSecondCounts) {
            if (lastSecondEpoch < 0) {
                lastSecondEpoch = epochSec;
            } else if (epochSec > lastSecondEpoch) {
                long diff = Math.min(epochSec - lastSecondEpoch, 60L);
                for (long i = 1; i <= diff; i++) {
                    lastSecondCounts.set((int) Math.floorMod(lastSecondEpoch + i, 60), 0);
                }
                lastSecondEpoch = epochSec;
            }
            lastSecondCounts.incrementAndGet((int) Math.floorMod(epochSec, 60));
        }

        // 记录在线活跃用户（近 15 分钟）
        if (userId != null) {
            onlineUsers.put(userId, nowMs);
        }

        // 使用访客标识/用户 ID/哈希 IP 去重统计日 UV
        String uvKey = resolveVisitorKey(request, request.getHeader("X-Visitor-Id"), userId);
        recordUv(bucket, uvKey);
    }

    public void recordPageVisit(String rawPath, String visitorId, HttpServletRequest request) {
        DailyBucket bucket = bucketForToday();
        String path = normalizePagePath(rawPath);
        Long userId = currentUserId();
        if (userId != null) {
            onlineUsers.put(userId, System.currentTimeMillis());
        }
        bucket.pendingPv.incrementAndGet();
        recordUv(bucket, resolveVisitorKey(request, visitorId, userId));
        if (!path.startsWith("/admin")) {
            recordPageHit(bucket, path);
        }
    }

    private void recordUv(DailyBucket bucket, String visitorKey) {
        if (!StringUtils.hasText(visitorKey)) return;
        String redisKey = UV_KEY_PREFIX + bucket.date;
        try {
            Long added = stringRedisTemplate.opsForSet().add(redisKey, visitorKey);
            if (added != null && added > 0) {
                Long size = stringRedisTemplate.opsForSet().size(redisKey);
                if (size != null && size == 1L) {
                    stringRedisTemplate.expire(redisKey, METRIC_KEY_TTL);
                }
            }
        } catch (Exception ignored) {
            if (bucket.fallbackUv.size() < MAX_FALLBACK_UV_KEYS) {
                bucket.fallbackUv.add(visitorKey);
            }
        }
    }

    private void recordPageHit(DailyBucket bucket, String path) {
        String redisKey = PAGE_KEY_PREFIX + bucket.date;
        try {
            Long val = stringRedisTemplate.opsForHash().increment(redisKey, path, 1L);
            if (val != null && val == 1L) {
                stringRedisTemplate.expire(redisKey, METRIC_KEY_TTL);
            }
        } catch (Exception ignored) {
            if (bucket.fallbackPages.size() < 200 || bucket.fallbackPages.containsKey(path)) {
                bucket.fallbackPages.computeIfAbsent(path, k -> new AtomicLong()).incrementAndGet();
            }
        }
    }

    private long getUvCount(LocalDate date, DailyBucket bucket) {
        try {
            Long size = stringRedisTemplate.opsForSet().size(UV_KEY_PREFIX + date);
            if (size != null && size > 0) {
                return size;
            }
        } catch (Exception ignored) {
            // fallback
        }
        return bucket != null && bucket.date.equals(date) ? bucket.fallbackUv.size() : 0L;
    }

    @Scheduled(fixedRate = 15_000)
    public void scheduledFlush() {
        pruneOnlineUsers();
        flushBucket(bucketForToday());
    }

    public synchronized void flushNow() {
        pruneOnlineUsers();
        flushBucket(bucketForToday());
    }

    private void flushBucket(DailyBucket bucket) {
        long pv = bucket.pendingPv.getAndSet(0L);
        long reqs = bucket.pendingApiRequests.getAndSet(0L);
        long errs = bucket.pendingApiErrors.getAndSet(0L);
        long lat = bucket.pendingLatencyMs.getAndSet(0L);
        long uv = getUvCount(bucket.date, bucket);

        if (pv == 0 && reqs == 0 && errs == 0 && lat == 0 && uv == 0) {
            return;
        }
        try {
            jdbcTemplate.update("""
                    INSERT INTO sys_daily_traffic (stat_date, pv_count, uv_count, api_requests, api_errors, total_latency_ms)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE
                      pv_count = pv_count + VALUES(pv_count),
                      uv_count = GREATEST(uv_count, VALUES(uv_count)),
                      api_requests = api_requests + VALUES(api_requests),
                      api_errors = api_errors + VALUES(api_errors),
                      total_latency_ms = total_latency_ms + VALUES(total_latency_ms)
                    """,
                    java.sql.Date.valueOf(bucket.date), pv, uv, reqs, errs, lat);
        } catch (Exception ex) {
            // 落盘失败时回滚增量，防止指标丢失
            bucket.pendingPv.addAndGet(pv);
            bucket.pendingApiRequests.addAndGet(reqs);
            bucket.pendingApiErrors.addAndGet(errs);
            bucket.pendingLatencyMs.addAndGet(lat);
            log.debug("Flush daily traffic metrics failed: {}", ex.getMessage());
        }
    }

    private void pruneOnlineUsers() {
        long cutoff = System.currentTimeMillis() - ONLINE_WINDOW_MS;
        onlineUsers.entrySet().removeIf(e -> e.getValue() < cutoff);
    }

    public double getRealtimeQps() {
        long nowSec = System.currentTimeMillis() / 1000L;
        int sum = 0;
        synchronized (lastSecondCounts) {
            if (lastSecondEpoch < 0 || nowSec - lastSecondEpoch >= 60) {
                return 0.0;
            }
            long gap = nowSec - lastSecondEpoch;
            int validSeconds = (int) Math.max(0, 60 - gap);
            for (int i = 0; i < validSeconds; i++) {
                sum += lastSecondCounts.get((int) Math.floorMod(lastSecondEpoch - i, 60));
            }
        }
        return Math.round((sum / 60.0) * 100.0) / 100.0;
    }

    public Map<String, Object> getSummarySnapshot() {
        flushNow();
        LocalDate today = LocalDate.now();
        Map<String, Object> todayRow = querySingleRow(
                "SELECT pv_count, uv_count, api_requests, api_errors, total_latency_ms FROM sys_daily_traffic WHERE stat_date = ?",
                java.sql.Date.valueOf(today));
        long totalUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0");
        long todayNewUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0 AND created_at >= ?", today.atStartOfDay());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalUsers", totalUsers);
        res.put("todayNewUsers", todayNewUsers);
        res.put("todayPv", toLong(todayRow.get("pv_count")));
        res.put("todayUv", Math.max(toLong(todayRow.get("uv_count")), getUvCount(today, currentBucket.get())));
        res.put("todayApiRequests", toLong(todayRow.get("api_requests")));
        res.put("onlineUsers15m", onlineUsers.size());
        res.put("realtimeQps", getRealtimeQps());
        return res;
    }

    public Map<String, Object> getTrafficStats(int days) {
        int safeDays = Math.min(Math.max(days, 7), 30);
        flushNow();

        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(safeDays - 1);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT stat_date, pv_count, uv_count, api_requests, api_errors, total_latency_ms
                FROM sys_daily_traffic
                WHERE stat_date >= ?
                ORDER BY stat_date ASC
                """, java.sql.Date.valueOf(startDate));

        Map<LocalDate, Map<String, Object>> byDate = new HashMap<>();
        for (Map<String, Object> r : rows) {
            Object d = r.get("stat_date");
            if (d instanceof java.sql.Date sd) {
                byDate.put(sd.toLocalDate(), r);
            } else if (d instanceof LocalDate ld) {
                byDate.put(ld, r);
            }
        }

        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        long periodPv = 0;
        long periodUvSum = 0;
        long periodReqs = 0;
        long periodErrors = 0;

        for (int i = 0; i < safeDays; i++) {
            LocalDate d = startDate.plusDays(i);
            Map<String, Object> r = byDate.get(d);
            long pv = r != null ? toLong(r.get("pv_count")) : 0L;
            long uv = r != null ? toLong(r.get("uv_count")) : 0L;
            if (d.equals(today)) {
                uv = Math.max(uv, getUvCount(today, currentBucket.get()));
            }
            long reqs = r != null ? toLong(r.get("api_requests")) : 0L;
            long errs = r != null ? toLong(r.get("api_errors")) : 0L;
            long lat = r != null ? toLong(r.get("total_latency_ms")) : 0L;
            double avgLat = reqs > 0 ? Math.round((lat * 10.0) / reqs) / 10.0 : 0.0;

            periodPv += pv;
            periodUvSum += uv;
            periodReqs += reqs;
            periodErrors += errs;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", d.toString());
            item.put("pv", pv);
            item.put("uv", uv);
            item.put("apiRequests", reqs);
            item.put("apiErrors", errs);
            item.put("avgLatencyMs", avgLat);
            dailyTrend.add(item);
        }

        Map<String, Object> totals = querySingleRow(
                "SELECT COALESCE(SUM(pv_count),0) AS pv, COALESCE(SUM(uv_count),0) AS uv_sum, COALESCE(SUM(api_requests),0) AS reqs, COALESCE(SUM(api_errors),0) AS errs, MIN(stat_date) AS first_date FROM sys_daily_traffic");
        Map<String, Object> todayRow = byDate.getOrDefault(today, Collections.emptyMap());
        long todayReqs = toLong(todayRow.get("api_requests"));
        long todayLat = toLong(todayRow.get("total_latency_ms"));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("days", safeDays);
        res.put("todayPv", toLong(todayRow.get("pv_count")));
        res.put("todayUv", Math.max(toLong(todayRow.get("uv_count")), getUvCount(today, currentBucket.get())));
        res.put("todayApiRequests", todayReqs);
        res.put("todayApiErrors", toLong(todayRow.get("api_errors")));
        res.put("todayAvgLatencyMs", todayReqs > 0 ? Math.round((todayLat * 10.0) / todayReqs) / 10.0 : 0.0);
        res.put("periodPv", periodPv);
        res.put("periodUvSum", periodUvSum);
        res.put("periodApiRequests", periodReqs);
        res.put("periodApiErrors", periodErrors);
        res.put("totalPv", toLong(totals.get("pv")));
        res.put("totalApiRequests", toLong(totals.get("reqs")));
        res.put("trackingSince", totals.get("first_date") != null ? totals.get("first_date").toString() : today.toString());
        res.put("onlineUsers15m", onlineUsers.size());
        res.put("realtimeQps", getRealtimeQps());
        res.put("dailyTrend", dailyTrend);
        res.put("realtimeTrend", buildRealtimeMinuteSeries(30));
        res.put("topPages", buildTopPages(today, 8));
        return res;
    }

    public Map<String, Object> getRegistrationStats(int days) {
        int safeDays = Math.min(Math.max(days, 7), 30);
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(safeDays - 1);

        long totalUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0");
        long activeUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0 AND status = 1");
        long todayNewUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0 AND created_at >= ?", today.atStartOfDay());
        long weekNewUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0 AND created_at >= ?", today.minusDays(6).atStartOfDay());
        long monthNewUsers = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0 AND created_at >= ?", today.minusDays(29).atStartOfDay());
        long usersBeforeWindow = queryLong("SELECT COUNT(*) FROM sys_user WHERE deleted = 0 AND created_at < ?", startDate.atStartOfDay());

        List<Map<String, Object>> regRows = jdbcTemplate.queryForList("""
                SELECT DATE(created_at) AS d, COUNT(*) AS cnt
                FROM sys_user
                WHERE deleted = 0 AND created_at >= ?
                GROUP BY DATE(created_at)
                ORDER BY d ASC
                """, startDate.atStartOfDay());

        Map<LocalDate, Long> regMap = new HashMap<>();
        for (Map<String, Object> r : regRows) {
            Object d = r.get("d");
            LocalDate ld = d instanceof java.sql.Date sd ? sd.toLocalDate() : (d instanceof LocalDate l ? l : LocalDate.parse(String.valueOf(d)));
            regMap.put(ld, toLong(r.get("cnt")));
        }

        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        long running = usersBeforeWindow;
        for (int i = 0; i < safeDays; i++) {
            LocalDate d = startDate.plusDays(i);
            long cnt = regMap.getOrDefault(d, 0L);
            running += cnt;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", d.toString());
            item.put("count", cnt);
            item.put("cumulative", running);
            dailyTrend.add(item);
        }

        List<Map<String, Object>> roleRows = jdbcTemplate.queryForList("""
                SELECT r.role_code, r.role_name, COUNT(DISTINCT ur.user_id) AS cnt
                FROM sys_role r
                LEFT JOIN sys_user_role ur ON ur.role_id = r.id
                LEFT JOIN sys_user u ON u.id = ur.user_id AND u.deleted = 0
                GROUP BY r.role_code, r.role_name
                ORDER BY cnt DESC
                """);
        List<Map<String, Object>> roleDist = new ArrayList<>();
        for (Map<String, Object> r : roleRows) {
            String code = Objects.toString(r.get("role_code"), "");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roleCode", code);
            m.put("roleName", ROLE_LABELS.getOrDefault(code, Objects.toString(r.get("role_name"), code)));
            m.put("value", toLong(r.get("cnt")));
            roleDist.add(m);
        }

        List<Map<String, Object>> recentRows = jdbcTemplate.queryForList("""
                SELECT u.id, u.username, u.nickname, u.email, u.status, u.created_at,
                       GROUP_CONCAT(r.role_code SEPARATOR ',') AS role_codes
                FROM sys_user u
                LEFT JOIN sys_user_role ur ON ur.user_id = u.id
                LEFT JOIN sys_role r ON r.id = ur.role_id
                WHERE u.deleted = 0
                GROUP BY u.id, u.username, u.nickname, u.email, u.status, u.created_at
                ORDER BY u.created_at DESC, u.id DESC
                LIMIT 8
                """);
        List<Map<String, Object>> recentUsers = new ArrayList<>();
        for (Map<String, Object> r : recentRows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", toLong(r.get("id")));
            m.put("username", Objects.toString(r.get("username"), ""));
            m.put("nickname", Objects.toString(r.get("nickname"), ""));
            m.put("emailMasked", maskEmail(Objects.toString(r.get("email"), "")));
            m.put("status", toLong(r.get("status")));
            m.put("role", pickPrimaryRoleLabel(Objects.toString(r.get("role_codes"), "")));
            m.put("createdAt", r.get("created_at") != null ? String.valueOf(r.get("created_at")).replace('T', ' ').substring(0, Math.min(19, String.valueOf(r.get("created_at")).length())) : "");
            recentUsers.add(m);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalUsers", totalUsers);
        res.put("activeUsers", activeUsers);
        res.put("todayNewUsers", todayNewUsers);
        res.put("weekNewUsers", weekNewUsers);
        res.put("monthNewUsers", monthNewUsers);
        res.put("dailyTrend", dailyTrend);
        res.put("roleDistribution", roleDist);
        res.put("recentUsers", recentUsers);
        return res;
    }

    private List<Map<String, Object>> buildRealtimeMinuteSeries(int minutes) {
        List<Map<String, Object>> list = new ArrayList<>(minutes);
        long nowEpochMin = System.currentTimeMillis() / 60_000L;
        LocalDateTime now = LocalDateTime.now();
        for (int i = minutes - 1; i >= 0; i--) {
            long targetEpochMin = nowEpochMin - i;
            MinuteSlot slot = minuteRing[(int) Math.floorMod(targetEpochMin, minuteRing.length)];
            long reqs = 0L;
            long errs = 0L;
            double avgLat = 0.0;
            if (slot.epochMinute == targetEpochMin) {
                reqs = slot.requests.get();
                errs = slot.errors.get();
                long lat = slot.totalLatencyMs.get();
                avgLat = reqs > 0 ? Math.round((lat * 10.0) / reqs) / 10.0 : 0.0;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", now.minusMinutes(i).format(HH_MM));
            m.put("requests", reqs);
            m.put("errors", errs);
            m.put("avgLatencyMs", avgLat);
            list.add(m);
        }
        return list;
    }

    private List<Map<String, Object>> buildTopPages(LocalDate date, int limit) {
        Map<String, Long> counts = new HashMap<>();
        try {
            Map<Object, Object> entries = stringRedisTemplate.opsForHash().entries(PAGE_KEY_PREFIX + date);
            for (Map.Entry<Object, Object> e : entries.entrySet()) {
                counts.put(String.valueOf(e.getKey()), toLong(e.getValue()));
            }
        } catch (Exception ignored) {
            // fallback
        }
        if (counts.isEmpty()) {
            DailyBucket bucket = currentBucket.get();
            if (bucket.date.equals(date)) {
                bucket.fallbackPages.forEach((k, v) -> counts.put(k, v.get()));
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(limit)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("path", e.getKey());
                    m.put("label", PAGE_LABELS.getOrDefault(e.getKey(), e.getKey()));
                    m.put("count", e.getValue());
                    return m;
                })
                .toList();
    }

    private String resolveVisitorKey(HttpServletRequest request, String visitorId, Long userId) {
        if (userId != null) {
            return "u:" + userId;
        }
        if (StringUtils.hasText(visitorId) && visitorId.length() <= 64 && visitorId.matches("^[A-Za-z0-9_-]+$")) {
            return "v:" + visitorId;
        }
        String ip = extractClientIp(request);
        return "ip:" + sha256Short(ip);
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) return "unknown";
        String xff = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(xff)) {
            int comma = xff.indexOf(',');
            return (comma > 0 ? xff.substring(0, comma) : xff).trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }

    private String normalizePagePath(String rawPath) {
        if (!StringUtils.hasText(rawPath)) return "/";
        String p = rawPath.trim();
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        int h = p.indexOf('#');
        if (h >= 0) p = p.substring(0, h);
        if (!p.startsWith("/")) p = "/" + p;
        p = p.replaceAll("/jobs/\\d+", "/jobs/:id");
        if (p.length() > 64) p = p.substring(0, 64);
        return p;
    }

    private Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof LoginUser lu) {
            return lu.getUserId();
        }
        return null;
    }

    private String sha256Short(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private String maskEmail(String email) {
        if (!StringUtils.hasText(email)) return "";
        int at = email.indexOf('@');
        if (at <= 1) return "***" + (at >= 0 ? email.substring(at) : "");
        return email.substring(0, Math.min(2, at)) + "***" + email.substring(at);
    }

    private String pickPrimaryRoleLabel(String roleCodes) {
        if (!StringUtils.hasText(roleCodes)) return "普通用户";
        if (roleCodes.contains("ROLE_SUPER_ADMIN")) return "超级管理员";
        if (roleCodes.contains("ROLE_ADMIN")) return "系统管理员";
        if (roleCodes.contains("ROLE_OPERATOR")) return "运营专员";
        if (roleCodes.contains("ROLE_PROMOTER")) return "推广员";
        return "普通用户";
    }

    private Map<String, Object> querySingleRow(String sql, Object... args) {
        try {
            List<Map<String, Object>> list = jdbcTemplate.queryForList(sql, args);
            return list.isEmpty() ? Collections.emptyMap() : list.get(0);
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private long queryLong(String sql, Object... args) {
        try {
            Long v = jdbcTemplate.queryForObject(sql, Long.class, args);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return 0L;
        }
    }

    private long toLong(Object v) {
        if (v instanceof Number n) return n.longValue();
        if (v == null) return 0L;
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
