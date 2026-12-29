package com.jobinsight.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class PasswordResetSendRequest {
    @NotBlank(message = "请输入用户名或绑定邮箱")
    private String account;

    @NotBlank(message = "验证码标识不能为空")
    private String captchaId;

    @NotBlank(message = "请输入图形验证码")
    private String captchaCode;
}
