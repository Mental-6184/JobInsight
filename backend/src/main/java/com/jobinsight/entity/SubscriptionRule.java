package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("subscription_rule")
public class SubscriptionRule {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String ruleName;
    private String targetCities;
    private String keywords;
    private String jobCategory;
    private Integer minSalary;
    private Integer enabled;
    private String notifyChannel;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
