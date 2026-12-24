package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.dto.SubscriptionDTO;
import com.jobinsight.entity.Job;
import com.jobinsight.entity.Notification;
import com.jobinsight.entity.SubscriptionRule;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.NotificationMapper;
import com.jobinsight.mapper.SubscriptionRuleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final SubscriptionRuleMapper ruleMapper;
    private final NotificationMapper notificationMapper;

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
     * 新岗位入库后异步匹配活跃订阅规则并写入站内通知（组合唯一键防重）
     */
    @Async
    public void matchAndNotifyJob(Job job) {
        if (job == null || !"ACTIVE".equals(job.getStatus())) return;
        List<SubscriptionRule> activeRules = ruleMapper.selectList(new LambdaQueryWrapper<SubscriptionRule>()
                .eq(SubscriptionRule::getEnabled, 1));
        for (SubscriptionRule rule : activeRules) {
            if (matchesRule(job, rule)) {
                try {
                    Notification n = new Notification();
                    n.setUserId(rule.getUserId());
                    n.setSubscriptionId(rule.getId());
                    n.setJobId(job.getId());
                    n.setTitle("订阅命中新岗位：" + job.getTitle());
                    n.setContent(String.format("匹配规则「%s」：工作城市 %s，薪资 %s",
                            rule.getRuleName(), job.getCity(), job.getSalaryRaw()));
                    n.setChannel("IN_APP");
                    n.setSendStatus("SENT");
                    n.setIsRead(0);
                    notificationMapper.insert(n);
                } catch (Exception ignored) {
                    // uk_user_sub_job 防止重复推送
                }
            }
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
