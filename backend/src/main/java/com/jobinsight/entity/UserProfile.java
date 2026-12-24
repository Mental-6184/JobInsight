package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_profile")
public class UserProfile {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String realName;
    private String school;
    private String major;
    private Integer graduationYear;
    private String education;
    private String skillsJson;
    private String resumeText;
    private String resumeFileName;
    private LocalDateTime resumeUpdatedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
