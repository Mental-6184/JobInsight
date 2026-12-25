package com.jobinsight.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.common.PageResult;
import com.jobinsight.common.Result;
import com.jobinsight.dto.JobQueryDTO;
import com.jobinsight.entity.JobApplication;
import com.jobinsight.entity.UserFavorite;
import com.jobinsight.mapper.JobApplicationMapper;
import com.jobinsight.mapper.UserFavoriteMapper;
import com.jobinsight.security.LoginUser;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.JobService;
import com.jobinsight.vo.JobDetailVO;
import com.jobinsight.vo.JobFilterOptionsVO;
import com.jobinsight.vo.JobVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "岗位检索", description = "校招岗位多条件筛选、详情与筛选项")
@RestController
@RequestMapping("/api/v1/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;
    private final UserFavoriteMapper favoriteMapper;
    private final JobApplicationMapper applicationMapper;

    @Operation(summary = "多条件分页查询岗位")
    @RateLimit(maxRequests = 180, windowSeconds = 60, keyPrefix = "rl:jobs:search")
    @GetMapping
    public Result<PageResult<JobVO>> search(JobQueryDTO query) {
        query.setOnlyPublic(true);
        return Result.success(jobService.searchJobs(query));
    }

    @Operation(summary = "获取筛选项字典")
    @GetMapping("/filters")
    public Result<JobFilterOptionsVO> filters() {
        return Result.success(jobService.getFilterOptions());
    }

    @Operation(summary = "获取岗位详情")
    @GetMapping("/{id}")
    public Result<JobDetailVO> detail(@PathVariable Long id) {
        LoginUser currentUser = SecurityUtils.getCurrentUserOrNull();
        boolean favorited = false;
        String appStatus = null;
        Long userId = null;
        if (currentUser != null) {
            userId = currentUser.getUserId();
            Long favCount = favoriteMapper.selectCount(new LambdaQueryWrapper<UserFavorite>()
                    .eq(UserFavorite::getUserId, userId)
                    .eq(UserFavorite::getJobId, id));
            favorited = favCount != null && favCount > 0;

            JobApplication app = applicationMapper.selectOne(new LambdaQueryWrapper<JobApplication>()
                    .eq(JobApplication::getUserId, userId)
                    .eq(JobApplication::getJobId, id)
                    .last("LIMIT 1"));
            if (app != null) {
                appStatus = app.getStatus();
            }
        }
        return Result.success(jobService.getJobDetail(id, userId, favorited, appStatus));
    }
}
