package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.entity.CampusTalk;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.CampusTalkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "宣讲与双选会", description = "宣讲会/双选会日程云端读写与管理员维护")
@RestController
@RequiredArgsConstructor
public class CampusTalkController {

    private final CampusTalkService campusTalkService;

    @Operation(summary = "前台已发布宣讲/双选会列表")
    @GetMapping("/api/v1/campus-talks")
    public Result<List<CampusTalk>> listPublic() {
        return Result.success(campusTalkService.listPublic());
    }

    @Operation(summary = "后台宣讲/双选会列表")
    @GetMapping("/api/v1/admin/campus-talks")
    public Result<List<CampusTalk>> listAdmin() {
        return Result.success(campusTalkService.listAdmin());
    }

    @Operation(summary = "后台新增宣讲/双选会")
    @PostMapping("/api/v1/admin/campus-talks")
    public Result<CampusTalk> create(@RequestBody CampusTalk req) {
        return Result.success(campusTalkService.create(SecurityUtils.getCurrentUserId(), req));
    }

    @Operation(summary = "后台编辑/隐藏宣讲/双选会")
    @PutMapping("/api/v1/admin/campus-talks/{id}")
    public Result<CampusTalk> update(@PathVariable Long id, @RequestBody CampusTalk req) {
        return Result.success(campusTalkService.update(id, req));
    }

    @Operation(summary = "后台删除宣讲/双选会")
    @DeleteMapping("/api/v1/admin/campus-talks/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        campusTalkService.delete(id);
        return Result.success();
    }
}
