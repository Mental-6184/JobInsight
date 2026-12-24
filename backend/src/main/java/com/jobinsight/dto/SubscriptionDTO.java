package com.jobinsight.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class SubscriptionDTO {
    @NotBlank(message = "订阅规则名称不能为空")
    private String ruleName;
    private String targetCities;
    private String keywords;
    private String jobCategory;
    @Min(value = 0, message = "最低月薪不能为负")
    private Integer minSalary;
    private Integer enabled = 1;
    private String notifyChannel = "IN_APP";
}
