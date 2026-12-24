package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("job_source")
public class JobSource {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long jobId;
    private String sourceType;
    private String sourceName;
    private String sourceJobId;
    private String sourceUrl;
    private String contentHash;
    private LocalDateTime syncedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
