package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.entity.Notification;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.SubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "站内消息", description = "订阅预警与站内通知历史")
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final SubscriptionService subscriptionService;

    @Operation(summary = "获取我的通知列表")
    @GetMapping
    public Result<List<Notification>> list() {
        return Result.success(subscriptionService.listUserNotifications(SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "标记单条通知已读")
    @PutMapping("/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        subscriptionService.markRead(SecurityUtils.getCurrentUserId(), id);
        return Result.success();
    }

    @Operation(summary = "全部标记已读")
    @PutMapping("/read-all")
    public Result<Void> markAllRead() {
        subscriptionService.markAllRead(SecurityUtils.getCurrentUserId());
        return Result.success();
    }
}
