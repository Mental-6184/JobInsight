package com.jobinsight.service.etl;

import com.jobinsight.service.AdminService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时岗位同步调度器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SyncScheduler {

    private final AdminService adminService;

    @Scheduled(cron = "0 0 3 * * ?")
    public void dailyIncrementalSync() {
        log.info("Starting scheduled daily incremental job sync...");
        adminService.triggerSync("SCHEDULE", "SYSTEM_SCHEDULER");
    }
}
