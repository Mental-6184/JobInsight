package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.dto.SubscriptionDTO;
import com.jobinsight.entity.SubscriptionRule;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.SubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "岗位订阅", description = "自定义校招岗位订阅规则管理")
@RestController
@RequestMapping("/api/v1/subscriptions")
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    @Operation(summary = "创建订阅规则")
    @PostMapping
    public Result<SubscriptionRule> create(@Valid @RequestBody SubscriptionDTO dto) {
        return Result.success(subscriptionService.createRule(SecurityUtils.getCurrentUserId(), dto));
    }

    @Operation(summary = "我的订阅规则列表")
    @GetMapping
    public Result<List<SubscriptionRule>> list() {
        return Result.success(subscriptionService.listUserRules(SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "更新订阅规则")
    @PutMapping("/{id}")
    public Result<SubscriptionRule> update(@PathVariable Long id, @Valid @RequestBody SubscriptionDTO dto) {
        return Result.success(subscriptionService.updateRule(SecurityUtils.getCurrentUserId(), id, dto));
    }

    @Operation(summary = "删除订阅规则")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        subscriptionService.deleteRule(SecurityUtils.getCurrentUserId(), id);
        return Result.success();
    }

    @Operation(summary = "立即按该规则回溯匹配在招岗位并推送站内通知")
    @PostMapping("/{id}/match-now")
    public Result<Map<String, Object>> matchNow(@PathVariable Long id) {
        return Result.success(subscriptionService.triggerManualMatch(SecurityUtils.getCurrentUserId(), id));
    }
}
