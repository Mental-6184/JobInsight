package com.jobinsight.service.etl;

import java.util.List;

/**
 * 外部招聘数据源抽象接口
 */
public interface DataSourceAdapter {

    String getSourceType();

    String getSourceName();

    boolean isConfigured();

    List<JobImportRow> fetchJobs();
}
