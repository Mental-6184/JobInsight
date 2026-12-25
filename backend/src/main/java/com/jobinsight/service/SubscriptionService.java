package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.dto.SubscriptionDTO;
import com.jobinsight.entity.Job;
import com.jobinsight.entity.Notification;
import com.jobinsight.entity.SubscriptionRule;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.mapper.NotificationMapper;
import com.jobinsight.mapper.SubscriptionRuleMapper;
import com.jobinsight.service.etl.JobPublishedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final SubscriptionRuleMapper ruleMapper;
    private final NotificationMapper notificationMapper;
    private final JobMapper jobMapper;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Value("${jobinsight.feishu.webhook-url:}")
    private String feishuWebhookUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    public SubscriptionRule createRule(Long userId, SubscriptionDTO dto) {
        SubscriptionRule rule = new SubscriptionRule();
        rule.setUserId(userId);
        copyFields(dto, rule);
        ruleMapper.insert(rule);
        return rule;
    }

    public List<SubscriptionRule> listUserRules(Long userId) {
        return ruleMapper.selectList(new LambdaQueryWrapper<SubscriptionRule>()
                .eq(SubscriptionRule::getUserId, userId)
                .orderByDesc(SubscriptionRule::getUpdatedAt));
    }

    public SubscriptionRule updateRule(Long userId, Long id, SubscriptionDTO dto) {
        SubscriptionRule rule = ruleMapper.selectById(id);
        if (rule == null) throw new BusinessException(404, "订阅规则不存在");
        if (!rule.getUserId().equals(userId)) throw new BusinessException(403, "无权操作他人订阅规则");
        copyFields(dto, rule);
        ruleMapper.updateById(rule);
        return rule;
    }

    public void deleteRule(Long userId, Long id) {
        SubscriptionRule rule = ruleMapper.selectById(id);
        if (rule == null) throw new BusinessException(404, "订阅规则不存在");
        if (!rule.getUserId().equals(userId)) throw new BusinessException(403, "无权删除他人订阅规则");
        ruleMapper.deleteById(id);
    }

    public List<Notification> listUserNotifications(Long userId) {
        return notificationMapper.selectList(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getCreatedAt)
                .last("LIMIT 100"));
    }

    public void markRead(Long userId, Long id) {
        Notification n = notificationMapper.selectById(id);
        if (n == null) throw new BusinessException(404, "通知不存在");
        if (!n.getUserId().equals(userId)) throw new BusinessException(403, "无权操作他人通知");
        n.setIsRead(1);
        n.setReadAt(LocalDateTime.now());
        notificationMapper.updateById(n);
    }

    public void markAllRead(Long userId) {
        List<Notification> unread = notificationMapper.selectList(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, 0));
        LocalDateTime now = LocalDateTime.now();
        for (Notification n : unread) {
            n.setIsRead(1);
            n.setReadAt(now);
            notificationMapper.updateById(n);
        }
    }

    /**
     * 监听岗位发布/激活事件：事务提交后异步匹配所有活跃订阅规则并推送通知
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onJobPublished(JobPublishedEvent event) {
        if (event == null || event.job() == null) return;
        matchAndNotifyJob(event.job());
    }

    /**
     * 新岗位入库后匹配活跃订阅规则并写入站内通知（组合唯一键防重）
     */
    public int matchAndNotifyJob(Job job) {
        if (job == null || !"ACTIVE".equals(job.getStatus()) || !"APPROVED".equals(job.getAuditStatus())) {
            return 0;
        }
        List<SubscriptionRule> activeRules = ruleMapper.selectList(new LambdaQueryWrapper<SubscriptionRule>()
                .eq(SubscriptionRule::getEnabled, 1));
        int notified = 0;
        for (SubscriptionRule rule : activeRules) {
            if (matchesRule(job, rule)) {
                if (insertNotificationSafely(
                        rule.getUserId(),
                        rule.getId(),
                        job.getId(),
                        "订阅命中新岗位：" + job.getTitle(),
                        String.format("匹配规则「%s」：城市 %s，薪资 %s，截止 %s",
                                rule.getRuleName(),
                                safeStr(job.getCity(), "全国"),
                                safeStr(job.getSalaryRaw(), "面议"),
                                safeStr(job.getDeadlineRaw(), "招满为止")),
                        rule.getNotifyChannel()
                )) {
                    notified++;
                }
            }
        }
        return notified;
    }

    /**
     * 立即回溯匹配指定订阅规则（匹配最近 200 条在招岗位，最多推送 10 条最新命中）
     */
    public Map<String, Object> triggerManualMatch(Long userId, Long ruleId) {
        SubscriptionRule rule = ruleMapper.selectById(ruleId);
        if (rule == null) throw new BusinessException(404, "订阅规则不存在");
        if (!rule.getUserId().equals(userId)) throw new BusinessException(403, "无权操作他人订阅规则");

        List<Job> recentActive = jobMapper.selectList(new LambdaQueryWrapper<Job>()
                .eq(Job::getStatus, "ACTIVE")
                .eq(Job::getAuditStatus, "APPROVED")
                .orderByDesc(Job::getLastVerifiedAt)
                .last("LIMIT 200"));

        int matched = 0;
        int newlyCreated = 0;
        for (Job job : recentActive) {
            if (!matchesRule(job, rule)) continue;
            matched++;
            if (newlyCreated < 10) {
                boolean ok = insertNotificationSafely(
                        userId,
                        rule.getId(),
                        job.getId(),
                        "订阅命中岗位：" + job.getTitle(),
                        String.format("规则「%s」即时扫描命中：城市 %s，薪资 %s，截止 %s",
                                rule.getRuleName(),
                                safeStr(job.getCity(), "全国"),
                                safeStr(job.getSalaryRaw(), "面议"),
                                safeStr(job.getDeadlineRaw(), "招满为止")),
                        "IN_APP"
                );
                if (ok) newlyCreated++;
            }
        }
        return Map.of("matchedCount", matched, "createdNotifications", newlyCreated);
    }

    /**
     * 每日扫描即将截止岗位（已收藏或处于待投递/已投递状态），推送截止预警站内信
     */
    public int scanAndNotifyUpcomingDeadlines(int daysAhead) {
        int safeDays = Math.max(1, Math.min(daysAhead, 30));
        List<Map<String, Object>> targets = jdbcTemplate.queryForList("""
                SELECT DISTINCT t.user_id AS userId, j.id AS jobId, j.title, j.city, j.deadline_date AS deadlineDate
                FROM (
                    SELECT user_id, job_id FROM user_favorite
                    UNION
                    SELECT user_id, job_id FROM job_application WHERE status IN ('TO_APPLY', 'APPLIED')
                ) t
                INNER JOIN job j ON j.id = t.job_id
                WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' AND j.status = 'ACTIVE'
                  AND j.deadline_date IS NOT NULL
                  AND j.deadline_date BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL ? DAY)
                """, safeDays);

        int sent = 0;
        for (Map<String, Object> row : targets) {
            Long uid = ((Number) row.get("userId")).longValue();
            Long jid = ((Number) row.get("jobId")).longValue();
            String title = String.valueOf(row.get("title"));
            String city = safeStr(row.get("city"), "全国");
            String deadline = String.valueOf(row.get("deadlineDate"));

            Long exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM notification WHERE user_id = ? AND job_id = ? AND subscription_id IS NULL AND title LIKE '截止预警%'",
                    Long.class, uid, jid
            );
            if (exists != null && exists > 0) continue;

            if (insertNotificationSafely(
                    uid, null, jid,
                    "截止预警：" + title,
                    String.format("你关注的岗位（%s）将于 %s 截止投递，请尽快确认进度。", city, deadline),
                    "IN_APP"
            )) {
                sent++;
            }
        }
        if (sent > 0) {
            log.info("Deadline alert scan sent {} notifications (within {} days)", sent, safeDays);
        }
        return sent;
    }

    private boolean insertNotificationSafely(Long userId, Long subscriptionId, Long jobId,
                                             String title, String content, String channel) {
        try {
            Notification n = new Notification();
            n.setUserId(userId);
            n.setSubscriptionId(subscriptionId);
            n.setJobId(jobId);
            n.setTitle(title.length() > 120 ? title.substring(0, 120) : title);
            n.setContent(content);
            n.setChannel(StringUtils.hasText(channel) ? channel : "IN_APP");
            n.setSendStatus("SENT");
            n.setIsRead(0);
            notificationMapper.insert(n);

            if ("FEISHU".equalsIgnoreCase(channel)) {
                sendFeishuWebhookIfConfigured(title, content);
            }
            return true;
        } catch (Exception ignored) {
            // uk_user_sub_job 防止重复推送
            return false;
        }
    }

    private void sendFeishuWebhookIfConfigured(String title, String content) {
        if (!StringUtils.hasText(feishuWebhookUrl) || !feishuWebhookUrl.startsWith("https://open.feishu.cn/")) {
            return;
        }
        try {
            Map<String, Object> body = Map.of(
                    "msg_type", "text",
                    "content", Map.of("text", "【JobInsight 职析预警】\n" + title + "\n" + content)
            );
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(feishuWebhookUrl.trim()))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                log.warn("Feishu webhook returned status {}", resp.statusCode());
            }
        } catch (Exception ex) {
            log.warn("Feishu webhook push failed: {}", ex.getMessage());
        }
    }

    private boolean matchesRule(Job job, SubscriptionRule rule) {
        if (StringUtils.hasText(rule.getTargetCities())) {
            boolean cityMatch = false;
            for (String c : rule.getTargetCities().split("[,，]")) {
                if (StringUtils.hasText(c) && job.getCity() != null && job.getCity().contains(c.trim())) {
                    cityMatch = true;
                    break;
                }
            }
            if (!cityMatch) return false;
        }
        if (StringUtils.hasText(rule.getJobCategory()) && !rule.getJobCategory().equals(job.getCategory())) {
            return false;
        }
        if (rule.getMinSalary() != null && rule.getMinSalary() > 0) {
            if (!"PARSED".equals(job.getSalaryParseStatus()) || job.getSalaryMax() == null
                    || job.getSalaryMax() < rule.getMinSalary()) {
                return false;
            }
        }
        if (StringUtils.hasText(rule.getKeywords())) {
            String text = ((job.getTitle() == null ? "" : job.getTitle()) + " "
                    + (job.getJdClean() == null ? "" : job.getJdClean())).toLowerCase(Locale.ROOT);
            boolean kwMatch = false;
            for (String kw : rule.getKeywords().split("[,，\\s]+")) {
                if (StringUtils.hasText(kw) && text.contains(kw.trim().toLowerCase(Locale.ROOT))) {
                    kwMatch = true;
                    break;
                }
            }
            if (!kwMatch) return false;
        }
        return true;
    }

    private String safeStr(Object v, String fallback) {
        if (v == null) return fallback;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? fallback : s;
    }

    private void copyFields(SubscriptionDTO dto, SubscriptionRule rule) {
        rule.setRuleName(dto.getRuleName().trim());
        rule.setTargetCities(dto.getTargetCities());
        rule.setKeywords(dto.getKeywords());
        rule.setJobCategory(dto.getJobCategory());
        rule.setMinSalary(dto.getMinSalary());
        rule.setEnabled(dto.getEnabled() == null ? 1 : dto.getEnabled());
        rule.setNotifyChannel(StringUtils.hasText(dto.getNotifyChannel()) ? dto.getNotifyChannel() : "IN_APP");
    }
}
