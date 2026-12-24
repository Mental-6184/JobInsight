package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.entity.SystemNotice;
import com.jobinsight.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "系统公告", description = "前台公开公告查询")
@RestController
@RequestMapping("/api/v1/notices")
@RequiredArgsConstructor
public class NoticeController {

    private final AdminService adminService;

    @Operation(summary = "获取已发布的系统公告")
    @GetMapping("/public")
    public Result<List<SystemNotice>> listPublic() {
        return Result.success(adminService.listPublicNotices());
    }
}
