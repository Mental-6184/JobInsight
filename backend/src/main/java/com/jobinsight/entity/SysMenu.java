package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_menu")
public class SysMenu {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long parentId;
    private String menuName;
    private String permissionCode;
    private String routePath;
    private String menuType;
    private Integer sortOrder;
    private String icon;
    private Integer visible;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
