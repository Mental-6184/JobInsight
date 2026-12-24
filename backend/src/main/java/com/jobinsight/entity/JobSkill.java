package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("job_skill")
public class JobSkill {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long jobId;
    private String skillName;
    private String skillCategory;
    private Integer isRequired;
    private String sourceType;
    private LocalDateTime createdAt;
}
