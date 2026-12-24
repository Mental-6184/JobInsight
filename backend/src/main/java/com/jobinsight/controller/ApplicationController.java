package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.dto.ApplicationCreateDTO;
import com.jobinsight.dto.ApplicationUpdateDTO;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.ApplicationService;
import com.jobinsight.vo.ApplicationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "投递看板", description = "个人求职投递记录与状态流转")
@RestController
@RequestMapping("/api/v1/applications")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationService applicationService;

    @Operation(summary = "创建或更新投递记录")
    @PostMapping
    public Result<ApplicationVO> create(@Valid @RequestBody ApplicationCreateDTO dto) {
        return Result.success(applicationService.create(SecurityUtils.getCurrentUserId(), dto));
    }

    @Operation(summary = "查询我的投递看板")
    @GetMapping
    public Result<List<ApplicationVO>> list(@RequestParam(required = false) String status) {
        return Result.success(applicationService.listByUser(SecurityUtils.getCurrentUserId(), status));
    }

    @Operation(summary = "修改投递状态或备注")
    @PutMapping("/{id}")
    public Result<ApplicationVO> update(@PathVariable Long id, @Valid @RequestBody ApplicationUpdateDTO dto) {
        return Result.success(applicationService.update(SecurityUtils.getCurrentUserId(), id, dto));
    }

    @Operation(summary = "删除投递记录")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        applicationService.delete(SecurityUtils.getCurrentUserId(), id);
        return Result.success();
    }
}
