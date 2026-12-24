package com.jobinsight.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AiQaRequest {
    @NotBlank(message = "提问内容不能为空")
    @Size(max = 500, message = "提问长度不能超过 500 字")
    private String question;

    /**
     * 选择的 Agent 代码：JOB_RAG / RESUME_MATCH / COMPANY_COMPARE / CAREER_PLANNER
     */
    private String agentCode;

    /**
     * 选择的模型配置 ID（可选）
     */
    private Long modelId;
}
