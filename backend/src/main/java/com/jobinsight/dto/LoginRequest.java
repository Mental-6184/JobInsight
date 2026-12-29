package com.jobinsight.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class LoginRequest {
    @NotBlank(message = "用户名不能为空")
    private String username;

    @NotBlank(message = "密码不能为空")
    private String password;

    @NotBlank(message = "验证码标识不能为空")
    private String captchaId;

    @NotBlank(message = "请输入图形验证码")
    private String captchaCode;

    @NotNull(message = "请先阅读并同意《服务条款》和《隐私权政策》")
    @AssertTrue(message = "请先阅读并同意《服务条款》和《隐私权政策》")
    private Boolean agreed;

    private Boolean rememberMe = false;
}
