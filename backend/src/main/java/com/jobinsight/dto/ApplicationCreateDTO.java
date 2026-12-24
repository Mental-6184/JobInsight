package com.jobinsight.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ApplicationCreateDTO {
    @NotNull(message = "岗位ID不能为空")
    private Long jobId;
    private String status = "TO_APPLY";
    private String notes;
}
