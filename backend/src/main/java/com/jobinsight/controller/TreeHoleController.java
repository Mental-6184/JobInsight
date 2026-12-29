package com.jobinsight.controller;

import com.jobinsight.common.PageResult;
import com.jobinsight.common.Result;
import com.jobinsight.entity.TreeHoleNote;
import com.jobinsight.security.LoginUser;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.TreeHoleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "每日一句与深夜树洞", description = "温润日签语录、匿名心情便签墙与温柔互动")
@RestController
@RequiredArgsConstructor
public class TreeHoleController {

    private final TreeHoleService treeHoleService;

    @Operation(summary = "获取每日一句（支持随机换一句）")
    @GetMapping("/api/v1/tree-hole/quote")
    public Result<Map<String, Object>> quote(@RequestParam(defaultValue = "false") boolean random) {
        return Result.success(treeHoleService.getDailyQuote(random));
    }

    @Operation(summary = "分页获取深夜树洞便签墙")
    @GetMapping("/api/v1/tree-hole/notes")
    public Result<PageResult<TreeHoleNote>> listNotes(
            @RequestParam(required = false) String mood,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return Result.success(treeHoleService.listNotes(mood, page, size));
    }

    @Operation(summary = "投递一条匿名心情便签")
    @RateLimit(maxRequests = 10, windowSeconds = 60, keyPrefix = "treehole_post")
    @PostMapping("/api/v1/tree-hole/notes")
    public Result<TreeHoleNote> createNote(@RequestBody Map<String, String> body) {
        LoginUser loginUser = SecurityUtils.getCurrentUserOrNull();
        Long userId = loginUser == null ? null : loginUser.getUserId();
        return Result.success(treeHoleService.createNote(
                body.get("content"),
                body.get("mood"),
                body.get("paperColor"),
                body.get("nickname"),
                userId
        ));
    }

    @Operation(summary = "给便签点抱抱或同感")
    @RateLimit(maxRequests = 60, windowSeconds = 60, keyPrefix = "treehole_react")
    @PostMapping("/api/v1/tree-hole/notes/{id}/react")
    public Result<TreeHoleNote> react(
            @PathVariable Long id,
            @RequestParam(defaultValue = "hug") String type
    ) {
        return Result.success(treeHoleService.react(id, type));
    }

    @Operation(summary = "运营/管理员移除不当树洞便签")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @DeleteMapping("/api/v1/admin/tree-hole/notes/{id}")
    public Result<Void> deleteNote(@PathVariable Long id) {
        treeHoleService.deleteNote(id);
        return Result.success();
    }
}
