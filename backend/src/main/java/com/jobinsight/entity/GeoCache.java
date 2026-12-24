package com.jobinsight.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("geo_cache")
public class GeoCache {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String addressKey;
    private String province;
    private String city;
    private String district;
    private String adcode;
    private BigDecimal lng;
    private BigDecimal lat;
    private String provider;
    private Integer hitCount;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
