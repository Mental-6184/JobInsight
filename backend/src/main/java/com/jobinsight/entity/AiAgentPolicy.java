package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_agent_policy")
public class AiAgentPolicy {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String agentCode;
    private String agentName;
    private String description;
    private Integer enabled;
    private String allowedRoles;
    private String allowedDatabases;
    private String systemPrompt;
    private Integer dailyQuota;
    private Long defaultModelId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
