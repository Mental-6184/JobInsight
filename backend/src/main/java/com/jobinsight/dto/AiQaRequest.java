package com.jobinsight.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class AiQaRequest {

    @Data
    public static class ChatMessage {
        private String role;
        private String content;
    }

    @NotBlank(message = "提问内容不能为空")
    @Size(max = 2000, message = "提问长度不能超过 2000 字")
    private String question;

    /**
     * 选择的 Agent 代码：JOB_RAG / RESUME_MATCH / COMPANY_COMPARE / CAREER_PLANNER
     */
    private String agentCode;

    /**
     * 对话模式：agent（默认，数据库 RAG 工具编排） / chat（自由对话，直连大模型无数据库限制）
     */
    private String chatMode;

    /**
     * 选择的模型配置 ID（可选）
     */
    private Long modelId;

    /**
     * 多轮对话历史（可选，后端仅保留最近 10 条有效消息）
     */
    private List<ChatMessage> history;
}
