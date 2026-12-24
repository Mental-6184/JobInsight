package com.jobinsight.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class JobSaveDTO {
    @NotBlank(message = "企业名称不能为空")
    private String companyName;
    private String industry;
    private String companyType;
    private String companyScale;
    private String companyWebsite;

    @NotBlank(message = "岗位名称不能为空")
    private String title;
    private String category;
    private String recruitType;
    private String recruitBatch;
    private String targetGradYears;
    private String province;
    private String city;
    private String district;
    private String rawLocation;
    private String salaryRaw;
    private String educationReq;
    private String experienceReq;
    private String majorReq;
    private String headcount;
    private String publishDate;
    private String deadlineRaw;
    private String referralCode;
    private String applyMethod;
    private String applyUrl;
    private String announcementUrl;
    private String highlights;
    private String bonusPoints;
    private String jdClean;
    private String status;
    private String auditStatus;
    private String linkParseStatus;
    private List<String> skills;
}
