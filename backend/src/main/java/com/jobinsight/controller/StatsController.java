package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.security.RateLimit;
import com.jobinsight.service.GeoService;
import com.jobinsight.service.SecurityTelemetryService;
import com.jobinsight.service.StatsService;
import com.jobinsight.service.TrafficMetricsService;
import com.jobinsight.vo.SecurityTelemetryVO;
import com.jobinsight.vo.StatsDashboardVO;
import com.jobinsight.vo.StatsOverviewVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "就业数据分析", description = "平台 KPI 概览与 ECharts 就业态势大屏数据")
@RestController
@RequestMapping("/api/v1/stats")
@RequiredArgsConstructor
public class StatsController {

    private final StatsService statsService;
    private final GeoService geoService;
    private final SecurityTelemetryService securityTelemetryService;
    private final TrafficMetricsService trafficMetricsService;

    @Operation(summary = "上报前台页面访问埋点（轻量匿名 PV/UV 统计）")
    @RateLimit(maxRequests = 120, windowSeconds = 60, keyPrefix = "rl:stats:visit")
    @PostMapping("/visit")
    public Result<Void> recordVisit(
            @RequestBody(required = false) Map<String, String> body,
            HttpServletRequest request) {
        String path = body != null ? body.getOrDefault("path", "/") : "/";
        String visitorId = body != null && body.get("visitorId") != null
                ? body.get("visitorId")
                : request.getHeader("X-Visitor-Id");
        trafficMetricsService.recordPageVisit(path, visitorId, request);
        return Result.success();
    }

    @Operation(summary = "检测当前访问者出口 IP、地理位置与运营商信息")
    @GetMapping("/ip-info")
    public Result<Map<String, Object>> ipInfo(HttpServletRequest request) {
        return Result.success(geoService.detectClientIpInfo(request));
    }

    @Operation(summary = "获取平台核心 KPI 概览")
    @GetMapping("/overview")
    public Result<StatsOverviewVO> overview() {
        return Result.success(statsService.getOverview());
    }

    @Operation(summary = "获取首页地图动态轮播公司坐标（公开轻量数据）")
    @GetMapping("/company-showcase")
    public Result<List<Map<String, Object>>> companyShowcase(@RequestParam(defaultValue = "40") int limit) {
        return Result.success(statsService.getCompanyLocationShowcase(limit));
    }

    @Operation(summary = "获取就业分析大屏全量图表数据")
    @GetMapping("/dashboard")
    public Result<StatsDashboardVO> dashboard() {
        return Result.success(statsService.getDashboard());
    }

    @Operation(summary = "获取脱敏后的实时安全态势聚合统计")
    @RateLimit(maxRequests = 30, windowSeconds = 60, keyPrefix = "rl:stats:sec")
    @GetMapping("/security-telemetry")
    public Result<SecurityTelemetryVO> securityTelemetry() {
        return Result.success(securityTelemetryService.getTelemetry());
    }
}
