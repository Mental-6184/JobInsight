package com.jobinsight.controller;

import com.jobinsight.common.PageResult;
import com.jobinsight.common.Result;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.FavoriteService;
import com.jobinsight.vo.JobVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "岗位收藏", description = "个人岗位收藏管理")
@RestController
@RequestMapping("/api/v1/favorites")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @Operation(summary = "收藏岗位")
    @PostMapping("/{jobId}")
    public Result<Void> add(@PathVariable Long jobId) {
        favoriteService.addFavorite(SecurityUtils.getCurrentUserId(), jobId);
        return Result.success();
    }

    @Operation(summary = "取消收藏")
    @DeleteMapping("/{jobId}")
    public Result<Void> remove(@PathVariable Long jobId) {
        favoriteService.removeFavorite(SecurityUtils.getCurrentUserId(), jobId);
        return Result.success();
    }

    @Operation(summary = "我的收藏列表")
    @GetMapping
    public Result<PageResult<JobVO>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(favoriteService.listFavorites(SecurityUtils.getCurrentUserId(), page, size));
    }
}
