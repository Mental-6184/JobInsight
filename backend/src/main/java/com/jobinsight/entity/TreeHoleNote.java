package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tree_hole_note")
public class TreeHoleNote {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String content;
    private String mood;
    private String paperColor;
    private String nickname;
    private Long userId;
    private Integer hugCount;
    private Integer empathyCount;
    private Integer pinned;
    private Integer status;
    private LocalDateTime createdAt;
    @TableLogic
    private Integer deleted;
}
