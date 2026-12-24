package com.jobinsight.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class JobVO {
    private Long id;
    private Long companyId;
    private String companyName;
    private String industry;
    private String companyType;
    private String title;
    private String category;
    private String recruitBatch;
    private String recruitType;
    private String targetGradYears;
    private String province;
    private String city;
    private String rawLocation;
    private String salaryRaw;
    private Integer salaryMin;
    private Integer salaryMax;
    private String salaryParseStatus;
    private String educationReq;
    private String majorReq;
    private String headcount;
    private LocalDate publishDate;
    private String deadlineRaw;
    private LocalDate deadlineDate;
    private String referralCode;
    private String applyMethod;
    private String applyUrl;
    private String announcementUrl;
    private String highlights;
    private String linkParseStatus;
    private String status;
    private String auditStatus;
    private BigDecimal lng;
    private BigDecimal lat;
    private String geoStatus;
    private Integer isDemo;
    private LocalDateTime lastVerifiedAt;
    private LocalDateTime updatedAt;
    private List<String> skills;
}
