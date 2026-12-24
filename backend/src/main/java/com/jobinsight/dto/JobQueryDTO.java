package com.jobinsight.dto;

import lombok.Data;

@Data
public class JobQueryDTO {
    private String keyword;
    private String companyName;
    private String province;
    private String city;
    private String industry;
    private String companyType;
    private String category;
    private String recruitType;
    private String education;
    private String recruitBatch;
    private String publishDateFrom;
    private String skill;
    private String status;
    private String auditStatus;
    private Integer salaryMin;
    private Integer salaryMax;
    private String sortBy = "updated_desc";
    private Integer page = 1;
    private Integer size = 20;
    private Boolean onlyPublic = true;
}
