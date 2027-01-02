package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.entity.InterviewPost;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.InterviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "面经复盘", description = "面经与笔试情报云端读写及后台管理")
@RestController
@RequiredArgsConstructor
public class InterviewController {

    private final InterviewService interviewService;

    @Operation(summary = "前台面经列表")
    @GetMapping("/api/v1/interviews")
    public Result<List<InterviewPost>> listPublic(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String round,
            @RequestParam(required = false) String difficulty) {
        return Result.success(interviewService.listPublic(keyword, round, difficulty));
    }

    @Operation(summary = "用户投稿面经")
    @RateLimit(maxRequests = 15, windowSeconds = 60, keyPrefix = "rl:interview:create")
    @PostMapping("/api/v1/interviews")
    public Result<InterviewPost> create(@RequestBody InterviewPost req) {
        return Result.success(interviewService.create(
                SecurityUtils.getCurrentUserId(),
                SecurityUtils.getCurrentUser().getUsername(),
                req,
                false
        ));
    }

    @Operation(summary = "面经点赞/取消点赞")
    @PostMapping("/api/v1/interviews/{id}/like")
    public Result<InterviewPost> toggleLike(@PathVariable Long id, @RequestBody(required = false) Map<String, Boolean> body) {
        boolean liked = body == null || Boolean.TRUE.equals(body.getOrDefault("liked", true));
        return Result.success(interviewService.toggleLike(id, liked));
    }

    @Operation(summary = "用户删除自己发布的面经（管理员/运营可删任意）")
    @DeleteMapping("/api/v1/interviews/{id}")
    public Result<Void> deleteOwn(@PathVariable Long id) {
        var user = SecurityUtils.getCurrentUser();
        boolean privileged = user.getRoles() != null && user.getRoles().stream()
                .anyMatch(r -> "ROLE_ADMIN".equals(r) || "ROLE_SUPER_ADMIN".equals(r) || "ROLE_OPERATOR".equals(r));
        interviewService.deleteByUser(id, user.getUserId(), privileged);
        return Result.success();
    }

    @Operation(summary = "后台面经管理列表")
    @GetMapping("/api/v1/admin/interviews")
    public Result<List<InterviewPost>> listAdmin(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status) {
        return Result.success(interviewService.listAdmin(keyword, status));
    }

    @Operation(summary = "后台新增官方/精选面经")
    @PostMapping("/api/v1/admin/interviews")
    public Result<InterviewPost> createAdmin(@RequestBody InterviewPost req) {
        return Result.success(interviewService.create(
                SecurityUtils.getCurrentUserId(),
                "平台官方整理",
                req,
                true
        ));
    }

    @Operation(summary = "后台编辑/隐藏恢复面经")
    @PutMapping("/api/v1/admin/interviews/{id}")
    public Result<InterviewPost> updateAdmin(@PathVariable Long id, @RequestBody InterviewPost req) {
        return Result.success(interviewService.updateAdmin(id, req));
    }

    @Operation(summary = "后台删除面经")
    @DeleteMapping("/api/v1/admin/interviews/{id}")
    public Result<Void> deleteAdmin(@PathVariable Long id) {
        interviewService.deleteAdmin(id);
        return Result.success();
    }
}
