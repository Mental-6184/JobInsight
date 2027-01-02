package com.jobinsight.service.etl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.CampusTalk;
import com.jobinsight.entity.Notification;
import com.jobinsight.entity.SysUser;
import com.jobinsight.mapper.CampusTalkMapper;
import com.jobinsight.mapper.NotificationMapper;
import com.jobinsight.mapper.SysUserMapper;
import com.jobinsight.service.AdminService;
import com.jobinsight.service.SubscriptionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 定时岗位同步与截止/宣讲会主动提醒调度器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SyncScheduler {

    private final AdminService adminService;
    private final SubscriptionService subscriptionService;
    private final CampusTalkMapper campusTalkMapper;
    private final SysUserMapper userMapper;
    private final NotificationMapper notificationMapper;
    private final JdbcTemplate jdbcTemplate;

    @Scheduled(cron = "0 5 0 * * ?")
    public void dailyExpireOverdueJobs() {
        int updated = jdbcTemplate.update(
                "UPDATE job SET status = 'EXPIRED', updated_at = NOW() " +
                        "WHERE deleted = 0 AND status = 'ACTIVE' AND deadline_date IS NOT NULL AND deadline_date < CURDATE()");
        if (updated > 0) {
            log.info("Daily overdue job expiration completed: marked {} jobs as EXPIRED", updated);
        }
    }

    @Scheduled(cron = "0 0 3 * * ?")
    public void dailyIncrementalSync() {
        log.info("Starting scheduled daily incremental job sync...");
        adminService.triggerSync("SCHEDULE", "SYSTEM_SCHEDULER");
    }

    @Scheduled(cron = "0 0 9 * * ?")
    public void dailyDeadlineAlert() {
        log.info("Starting scheduled upcoming deadline alert scan...");
        subscriptionService.scanAndNotifyUpcomingDeadlines(3);
    }

    @Scheduled(cron = "0 30 8 * * ?")
    public void dailyCampusTalkAlert() {
        String tomorrow = LocalDate.now().plusDays(1).toString();
        List<CampusTalk> talks = campusTalkMapper.selectList(new LambdaQueryWrapper<CampusTalk>()
                .eq(CampusTalk::getStatus, "PUBLISHED")
                .eq(CampusTalk::getEventDate, tomorrow));
        if (talks.isEmpty()) {
            return;
        }
        List<SysUser> activeUsers = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getStatus, 1));
        int sent = 0;
        for (CampusTalk talk : talks) {
            String title = "【明日宣讲提醒】" + talk.getOrganizer() + " · " + talk.getTitle();
            String content = String.format("时间：%s %s-%s | 形式：%s | 地点：%s",
                    talk.getEventDate(), talk.getStartTime(), talk.getEndTime(), talk.getMode(), talk.getLocation());
            for (SysUser user : activeUsers) {
                Long exists = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                        .eq(Notification::getUserId, user.getId())
                        .eq(Notification::getTitle, title));
                if (exists != null && exists > 0) {
                    continue;
                }
                Notification n = new Notification();
                n.setUserId(user.getId());
                n.setChannel("SITE");
                n.setSendStatus("SENT");
                n.setTitle(title);
                n.setContent(content);
                n.setIsRead(0);
                notificationMapper.insert(n);
                sent++;
            }
        }
        log.info("Daily campus talk reminder finished: talks={}, notifications={}", talks.size(), sent);
    }
}
