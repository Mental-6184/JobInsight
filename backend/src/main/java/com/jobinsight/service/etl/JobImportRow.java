package com.jobinsight.service.etl;

import lombok.Data;

@Data
public class JobImportRow {
    private String sourceType;
    private String sourceName;
    private String sourceJobId;
    private String sourceUrl;
    private String companyName;
    private String industry;
    private String companyType;
    private String companyScale;
    private String title;
    private String category;
    private String recruitType;
    private String recruitBatch;
    private String targetGradYears;
    private String location;
    private String salaryRaw;
    private String educationReq;
    private String experienceReq;
    private String majorReq;
    private String headcount;
    private String publishDate;
    private String deadlineRaw;
    private String referralCode;
    private String applyMethod;
    private String announcementUrl;
    private String highlights;
    private String linkParseStatus;
    private String jdRaw;
    private String applyUrl;
    private String skillsRaw;
    private boolean demo;
}
