package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("campus_talk")
public class CampusTalk {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private String organizer;
    private String eventDate;
    private String startTime;
    private String endTime;
    private String mode;
    private String location;
    private String link;
    private String status;
    private Integer isOfficial;
    private Long createdBy;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
