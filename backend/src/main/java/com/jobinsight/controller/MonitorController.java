package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.service.SystemMonitorService;
import com.jobinsight.service.TrafficMetricsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

@Tag(name = "系统与流量监控", description = "仅管理员可访问：访问量 PV/UV、注册增长趋势与服务器负载指标")
@RestController
@RequestMapping("/api/v1/admin/monitor")
@RequiredArgsConstructor
public class MonitorController {

    private final SystemMonitorService systemMonitorService;
    private final TrafficMetricsService trafficMetricsService;

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Operation(summary = "获取访问量、注册量与服务器负载全景指标（仅管理员）")
    @GetMapping("/overview")
    public Result<Map<String, Object>> overview(@RequestParam(defaultValue = "14") int days) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("collectedAt", LocalDateTime.now().format(DT_FMT));
        data.put("server", systemMonitorService.getServerMetrics());
        data.put("traffic", trafficMetricsService.getTrafficStats(days));
        data.put("registration", trafficMetricsService.getRegistrationStats(days));
        return Result.success(data);
    }

    @Operation(summary = "获取轻量级运行与用户摘要（供概览看板使用，仅管理员）")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.success(trafficMetricsService.getSummarySnapshot());
    }
}
