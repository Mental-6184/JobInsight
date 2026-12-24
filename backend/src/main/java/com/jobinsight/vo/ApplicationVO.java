package com.jobinsight.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ApplicationVO {
    private Long id;
    private Long jobId;
    private String jobTitle;
    private String companyName;
    private String city;
    private String salaryRaw;
    private String applyUrl;
    private String status;
    private String notes;
    private LocalDateTime appliedAt;
    private LocalDateTime statusUpdatedAt;
}
