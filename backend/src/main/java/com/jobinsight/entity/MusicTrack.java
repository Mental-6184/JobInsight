package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("music_track")
public class MusicTrack {
    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;
    private String artist;
    /** 分类：GEM / JAY / EMO / INSTRUMENTAL */
    private String category;
    /** 原始或存储文件名（uploaded MP3 文件名） */
    private String fileName;
    /** 前端可直接播放的音频地址（内置 /music/xxx.mp3 或上传 /api/v1/music/files/xxx.mp3） */
    private String fileUrl;
    private Integer durationSec;
    private Integer sortOrder;
    private Integer enabled;
    private Integer isBuiltin;
    private Long playCount;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}
