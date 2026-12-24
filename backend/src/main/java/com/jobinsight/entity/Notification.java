package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notification")
public class Notification {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long subscriptionId;
    private Long jobId;
    private String title;
    private String content;
    private String channel;
    private String sendStatus;
    private String failReason;
    private Integer isRead;
    private LocalDateTime readAt;
    private LocalDateTime createdAt;
}
