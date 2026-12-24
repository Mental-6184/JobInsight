package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.dto.PasswordUpdateRequest;
import com.jobinsight.dto.PreferenceUpdateRequest;
import com.jobinsight.dto.ProfileUpdateRequest;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.UserService;
import com.jobinsight.vo.UserProfileVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "个人中心", description = "个人资料、求职偏好与密码管理")
@RestController
@RequestMapping("/api/v1/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Operation(summary = "获取个人资料与求职偏好")
    @GetMapping("/profile")
    public Result<UserProfileVO> getProfile() {
        return Result.success(userService.getProfile(SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "更新个人资料")
    @PutMapping("/profile")
    public Result<Void> updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
        userService.updateProfile(SecurityUtils.getCurrentUserId(), request);
        return Result.success();
    }

    @Operation(summary = "更新求职偏好")
    @PutMapping("/preference")
    public Result<Void> updatePreference(@Valid @RequestBody PreferenceUpdateRequest request) {
        userService.updatePreference(SecurityUtils.getCurrentUserId(), request);
        return Result.success();
    }

    @Operation(summary = "修改密码")
    @PutMapping("/password")
    public Result<Void> updatePassword(@Valid @RequestBody PasswordUpdateRequest request) {
        userService.updatePassword(SecurityUtils.getCurrentUserId(), request);
        return Result.success();
    }
}
