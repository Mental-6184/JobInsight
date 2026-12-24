package com.jobinsight.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class JobDetailVO extends JobVO {
    private String district;
    private String experienceReq;
    private String jdRaw;
    private String jdClean;
    private String bonusPoints;
    private String companyScale;
    private String companyWebsite;
    private String companyDescription;
    private String sourceType;
    private String sourceName;
    private String sourceUrl;
    private LocalDateTime firstSeenAt;
    private Boolean favorited;
    private String applicationStatus;
    private List<JobVO> relatedJobs;
}
