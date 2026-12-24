package com.jobinsight.common;

import com.baomidou.mybatisplus.core.metadata.IPage;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * 统一分页响应结构
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PageResult<T> {

    private List<T> records;
    private long total;
    private long page;
    private long size;

    public static <T> PageResult<T> of(IPage<T> pageData) {
        if (pageData == null) {
            return new PageResult<>(Collections.emptyList(), 0, 1, 20);
        }
        return new PageResult<>(
                pageData.getRecords(),
                pageData.getTotal(),
                pageData.getCurrent(),
                pageData.getSize()
        );
    }
}
