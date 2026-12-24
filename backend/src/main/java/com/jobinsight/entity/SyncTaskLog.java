package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sync_task_log")
public class SyncTaskLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String sourceType;
    private String sourceName;
    private String triggerType;
    private String triggeredBy;
    private String status;
    private Integer totalRead;
    private Integer insertedCount;
    private Integer updatedCount;
    private Integer invalidatedCount;
    private Integer failedCount;
    private Long durationMs;
    private String errorSummary;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
}
