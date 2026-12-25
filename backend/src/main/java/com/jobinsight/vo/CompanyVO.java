package com.jobinsight.vo;

import lombok.Data;

import java.util.List;

@Data
public class CompanyVO {
    private Long id;
    private String name;
    private String industry;
    private String scale;
    private String companyType;
    private String website;
    private String city;
    private String description;
    private Long activeJobCount;
    private List<JobVO> previewJobs;
}
