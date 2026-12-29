package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_workspace_doc")
public class UserWorkspaceDoc {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String docType;
    private String contentJson;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
