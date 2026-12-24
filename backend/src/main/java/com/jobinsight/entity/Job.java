package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("job")
public class Job {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long companyId;
    private String title;
    private String category;
    private String recruitBatch;
    private String province;
    private String city;
    private String district;
    private String rawLocation;
    private String salaryRaw;
    private Integer salaryMin;
    private Integer salaryMax;
    private String salaryCurrency;
    private String salaryPeriod;
    private BigDecimal salaryMonths;
    private String salaryParseStatus;
    private String educationReq;
    private String experienceReq;
    private String majorReq;
    private String targetGradYears;
    private String recruitType;
    private String headcount;
    private LocalDate publishDate;
    private String deadlineRaw;
    private LocalDate deadlineDate;
    private String referralCode;
    private String applyMethod;
    private String announcementUrl;
    private String highlights;
    private String linkParseStatus;
    private Long createdBy;
    private String jdRaw;
    private String jdClean;
    private String bonusPoints;
    private String applyUrl;
    private String status;
    private String auditStatus;
    private BigDecimal lng;
    private BigDecimal lat;
    private String geoStatus;
    private String idempotentKey;
    private Integer isDemo;
    private LocalDateTime firstSeenAt;
    private LocalDateTime lastVerifiedAt;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
