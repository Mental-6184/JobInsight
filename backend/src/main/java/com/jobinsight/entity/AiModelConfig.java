package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("ai_model_config")
public class AiModelConfig {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String provider;
    private String modelId;
    private String baseUrl;
    private String apiKey;
    private BigDecimal temperature;
    private BigDecimal topP;
    private Integer maxTokens;
    private Integer thinkingEnabled;
    private String reasoningEffort;
    private Integer isDefault;
    private Integer enabled;
    private String allowedRoles;
    private String description;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
