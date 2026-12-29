package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.dto.LoginRequest;
import com.jobinsight.dto.PasswordResetConfirmRequest;
import com.jobinsight.dto.PasswordResetSendRequest;
import com.jobinsight.dto.RegisterRequest;
import com.jobinsight.security.RateLimit;
import com.jobinsight.service.AuthService;
import com.jobinsight.service.CaptchaService;
import com.jobinsight.vo.CaptchaVO;
import com.jobinsight.vo.LoginVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@Tag(name = "认证管理", description = "图形验证码、注册、登录、退出登录")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final CaptchaService captchaService;

    @Operation(summary = "获取图形验证码")
    @RateLimit(maxRequests = 40, windowSeconds = 60, keyPrefix = "rl:captcha")
    @GetMapping("/captcha")
    public Result<CaptchaVO> captcha() {
        return Result.success(captchaService.generate());
    }

    @Operation(summary = "用户注册")
    @RateLimit(maxRequests = 10, windowSeconds = 60, keyPrefix = "rl:register")
    @PostMapping("/register")
    public Result<Void> register(@Valid @RequestBody RegisterRequest request) {
        captchaService.verifyAndConsume(request.getCaptchaId(), request.getCaptchaCode());
        authService.register(request);
        return Result.success();
    }

    @Operation(summary = "用户登录")
    @RateLimit(maxRequests = 20, windowSeconds = 60, keyPrefix = "rl:login")
    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginRequest request) {
        captchaService.verifyAndConsume(request.getCaptchaId(), request.getCaptchaCode());
        return Result.success(authService.login(request));
    }

    @Operation(summary = "退出登录")
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        authService.logout(request.getHeader("Authorization"));
        return Result.success();
    }

    @Operation(summary = "发送找回密码邮箱验证码")
    @RateLimit(maxRequests = 6, windowSeconds = 60, keyPrefix = "rl:pwd-reset-send")
    @PostMapping("/password-reset/send")
    public Result<java.util.Map<String, Object>> sendPasswordReset(@Valid @RequestBody PasswordResetSendRequest request) {
        captchaService.verifyAndConsume(request.getCaptchaId(), request.getCaptchaCode());
        return Result.success(authService.sendPasswordResetCode(request.getAccount()));
    }

    @Operation(summary = "校验验证码并重置密码")
    @RateLimit(maxRequests = 10, windowSeconds = 60, keyPrefix = "rl:pwd-reset-confirm")
    @PostMapping("/password-reset/confirm")
    public Result<Void> confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        authService.confirmPasswordReset(request);
        return Result.success();
    }
}
