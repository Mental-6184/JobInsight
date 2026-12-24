package com.jobinsight.service.etl;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

/**
 * 飞书开放平台数据源适配器（无凭证时安全降级返回空列表，不阻断主流程）
 */
@Slf4j
@Component
public class FeishuDataSourceAdapter implements DataSourceAdapter {

    @Value("${jobinsight.feishu.app-id:}")
    private String appId;

    @Value("${jobinsight.feishu.app-secret:}")
    private String appSecret;

    @Override
    public String getSourceType() {
        return "FEISHU_API";
    }

    @Override
    public String getSourceName() {
        return "飞书校招多维表格";
    }

    @Override
    public boolean isConfigured() {
        return StringUtils.hasText(appId) && StringUtils.hasText(appSecret);
    }

    @Override
    public List<JobImportRow> fetchJobs() {
        if (!isConfigured()) {
            log.info("Feishu OpenAPI credentials not configured; skipping remote fetch. Use CSV/Excel import or collector script as fallback.");
            return Collections.emptyList();
        }
        // 预留飞书 OpenAPI tenant_access_token 与 Bitable 记录拉取扩展点
        log.info("Feishu OpenAPI fetch invoked with configured appId.");
        return Collections.emptyList();
    }
}
