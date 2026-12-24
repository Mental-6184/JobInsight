package com.jobinsight.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.util.List;

@Data
public class ProfileUpdateRequest {
    private String nickname;
    private String avatar;
    @Email(message = "邮箱格式不正确")
    private String email;
    private String phone;
    private String realName;
    private String school;
    private String major;
    @Min(2000)
    @Max(2035)
    private Integer graduationYear;
    private String education;
    private List<String> skills;
}
