package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.security.RateLimit;
import com.jobinsight.service.GeoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "地图分布", description = "全国省份热力分布与省内城市下钻聚合数据")
@RestController
@RequestMapping("/api/v1/map")
@RequiredArgsConstructor
public class MapController {

    private final GeoService geoService;

    @Operation(summary = "获取全国/分省岗位热力与城市聚合分布")
    @RateLimit(maxRequests = 30, windowSeconds = 60, keyPrefix = "rl:map:dist")
    @GetMapping("/distribution")
    public Result<Map<String, Object>> distribution(
            @RequestParam(required = false) String province,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String companyType,
            @RequestParam(required = false) String recruitBatch,
            @RequestParam(required = false) String keyword) {
        return Result.success(geoService.getMapDistribution(province, city, category, companyType, recruitBatch, keyword));
    }
}
