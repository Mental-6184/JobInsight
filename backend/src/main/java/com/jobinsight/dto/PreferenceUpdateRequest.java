package com.jobinsight.dto;

import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class PreferenceUpdateRequest {
    private String targetCities;
    private String targetCategories;
    @Min(value = 0, message = "期望最低薪资不能为负")
    private Integer expectedSalaryMin;
    @Min(value = 0, message = "期望最高薪资不能为负")
    private Integer expectedSalaryMax;
    private String recruitBatch;
}
