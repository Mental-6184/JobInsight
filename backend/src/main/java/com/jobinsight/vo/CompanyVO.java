package com.jobinsight.vo;

import lombok.Data;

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
}
