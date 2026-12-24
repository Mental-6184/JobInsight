package com.jobinsight.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class UserProfileVO {
    private Long userId;
    private String username;
    private String nickname;
    private String avatar;
    private String email;
    private String phone;
    private List<String> roles;
    private String realName;
    private String school;
    private String major;
    private Integer graduationYear;
    private String education;
    private List<String> skills;
    private String resumeFileName;
    private boolean hasResumeText;
    private String targetCities;
    private String targetCategories;
    private Integer expectedSalaryMin;
    private Integer expectedSalaryMax;
    private String recruitBatch;
}
