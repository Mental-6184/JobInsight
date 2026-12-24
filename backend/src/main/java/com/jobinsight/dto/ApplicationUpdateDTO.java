package com.jobinsight.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ApplicationUpdateDTO {
    @NotBlank(message = "投递状态不能为空")
    private String status;
    private String notes;
}
