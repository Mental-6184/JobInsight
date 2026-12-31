package com.jobinsight.controller;

import com.jobinsight.common.PageResult;
import com.jobinsight.common.Result;
import com.jobinsight.dto.JobQueryDTO;
import com.jobinsight.dto.JobSaveDTO;
import com.jobinsight.dto.UrlParseRequestDTO;
import com.jobinsight.entity.*;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.AdminAiService;
import com.jobinsight.service.AdminService;
import com.jobinsight.service.GeoService;
import com.jobinsight.service.JobService;
import com.jobinsight.service.etl.JobImportService;
import com.jobinsight.service.etl.UrlContentExtractorService;
import com.jobinsight.vo.JobVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Tag(name = "后台管理", description = "岗位录入与治理、链接解析、飞书爬虫同步、内容管理、用户权限与审计日志")
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final AdminAiService adminAiService;
    private final JobService jobService;
    private final JobImportService jobImportService;
    private final UrlContentExtractorService urlContentExtractorService;
    private final GeoService geoService;

    @Operation(summary = "后台查询全量岗位（含待审核/已下架）")
    @GetMapping("/jobs")
    public Result<PageResult<JobVO>> listJobs(JobQueryDTO query) {
        query.setOnlyPublic(false);
        return Result.success(jobService.searchJobs(query));
    }

    @Operation(summary = "获取单条岗位完整编辑信息")
    @GetMapping("/jobs/{id}")
    public Result<JobSaveDTO> getJobForEdit(@PathVariable Long id) {
        return Result.success(adminService.getJobForEdit(id));
    }

    @Operation(summary = "管理员/推广员录入新招聘岗位")
    @PostMapping("/jobs")
    public Result<Job> createJob(@Valid @RequestBody JobSaveDTO dto) {
        return Result.success(adminService.createOrUpdateJob(
                null, dto, SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUser().getUsername()));
    }

    @Operation(summary = "管理员/推广员编辑完善招聘岗位")
    @PutMapping("/jobs/{id}")
    public Result<Job> updateJob(@PathVariable Long id, @Valid @RequestBody JobSaveDTO dto) {
        return Result.success(adminService.createOrUpdateJob(
                id, dto, SecurityUtils.getCurrentUserId(), SecurityUtils.getCurrentUser().getUsername()));
    }

    @Operation(summary = "智能解析招聘链接或原始文本并抽取结构化岗位字段")
    @RateLimit(maxRequests = 10, windowSeconds = 60, keyPrefix = "rl:admin:parseurl")
    @PostMapping("/jobs/parse-url")
    public Result<JobSaveDTO> parseJobUrl(@RequestBody UrlParseRequestDTO req) {
        return Result.success(urlContentExtractorService.parseUrlOrText(req.getUrl(), req.getRawText()));
    }

    @Operation(summary = "一键抓取已有岗位外链内容并补全 JD 与结构化字段")
    @PostMapping("/jobs/{id}/enrich-link")
    public Result<Job> enrichJobLink(@PathVariable Long id) {
        return Result.success(adminService.enrichJobFromLink(id));
    }

    @Operation(summary = "审核或上下架岗位")
    @PutMapping("/jobs/{id}/status")
    public Result<Void> updateJobStatus(
            @PathVariable Long id,
            @RequestParam(required = false) String auditStatus,
            @RequestParam(required = false) String status) {
        adminService.updateJobAuditAndStatus(id, auditStatus, status);
        return Result.success();
    }

    @Operation(summary = "删除岗位")
    @DeleteMapping("/jobs/{id}")
    public Result<Void> deleteJob(@PathVariable Long id) {
        adminService.deleteJob(id);
        return Result.success();
    }

    @Operation(summary = "批量导入 CSV / Excel (.xlsx) / JSON 岗位数据")
    @RateLimit(maxRequests = 5, windowSeconds = 60, keyPrefix = "rl:admin:import")
    @PostMapping("/jobs/import")
    public Result<SyncTaskLog> importJobs(@RequestParam("file") MultipartFile file) {
        String operator = SecurityUtils.getCurrentUser().getUsername();
        return Result.success(jobImportService.importFile(file, operator));
    }

    @Operation(summary = "导出岗位列表 CSV（内置 CsvSecurityUtil 防公式注入）")
    @RateLimit(maxRequests = 5, windowSeconds = 60, keyPrefix = "rl:admin:export")
    @GetMapping("/jobs/export")
    public ResponseEntity<byte[]> exportJobs(JobQueryDTO query) {
        query.setPage(1);
        query.setSize(5000);
        PageResult<JobVO> res = jobService.searchJobs(query);
        byte[] csv = jobImportService.exportJobsCsv(res.getRecords());
        String filename = URLEncoder.encode("JobInsight_岗位导出.csv", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    @Operation(summary = "下载标准 Excel 导入模板")
    @GetMapping("/jobs/template")
    public ResponseEntity<byte[]> downloadTemplate() {
        byte[] bytes = jobImportService.generateExcelTemplate();
        String filename = URLEncoder.encode("JobInsight_岗位导入模板.xlsx", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(bytes);
    }

    @Operation(summary = "手动触发数据源同步（OpenAPI 优先，自动回退 Python 飞书爬虫）")
    @PostMapping("/sync/trigger")
    public Result<SyncTaskLog> triggerSync() {
        return Result.success(adminService.triggerSync("MANUAL", SecurityUtils.getCurrentUser().getUsername()));
    }

    @Operation(summary = "一键运行 Python 飞书多维表格爬虫同步（默认异步后台执行，防 Nginx 120s 超时）")
    @PostMapping("/sync/feishu-crawler")
    public Result<SyncTaskLog> runFeishuCrawler(
            @RequestParam(defaultValue = "2026-10-01") String sinceDate,
            @RequestParam(defaultValue = "true") boolean enrichLinks,
            @RequestParam(defaultValue = "60") int maxEnrich,
            @RequestParam(defaultValue = "true") boolean async) {
        String operator = SecurityUtils.getCurrentUser().getUsername();
        if (async) {
            return Result.success(adminService.startFeishuCrawlerSyncAsync(sinceDate, enrichLinks, maxEnrich, operator));
        }
        return Result.success(adminService.runFeishuCrawlerSync(sinceDate, enrichLinks, maxEnrich, "MANUAL", operator));
    }

    @Operation(summary = "查询同步任务日志")
    @GetMapping("/sync/logs")
    public Result<PageResult<SyncTaskLog>> syncLogs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(adminService.listSyncLogs(page, size));
    }

    @Operation(summary = "手动触发地理编码补全")
    @PostMapping("/geo/complete")
    public Result<Map<String, Integer>> completeGeo(@RequestParam(defaultValue = "100") int limit) {
        int updated = geoService.completePendingGeocoding(limit);
        return Result.success(Map.of("updatedCount", updated));
    }

    @Operation(summary = "敏感词列表")
    @GetMapping("/sensitive-words")
    public Result<List<SensitiveWord>> listSensitiveWords() {
        return Result.success(adminService.listSensitiveWords());
    }

    @Operation(summary = "新增或更新敏感词")
    @PostMapping("/sensitive-words")
    public Result<SensitiveWord> saveSensitiveWord(@RequestBody SensitiveWord sw) {
        return Result.success(adminService.saveSensitiveWord(sw, SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "删除敏感词")
    @DeleteMapping("/sensitive-words/{id}")
    public Result<Void> deleteSensitiveWord(@PathVariable Long id) {
        adminService.deleteSensitiveWord(id);
        return Result.success();
    }

    @Operation(summary = "后台公告列表")
    @GetMapping("/notices")
    public Result<List<SystemNotice>> listNotices() {
        return Result.success(adminService.listAllNotices());
    }

    @Operation(summary = "发布或更新公告")
    @PostMapping("/notices")
    public Result<SystemNotice> saveNotice(@RequestBody SystemNotice notice) {
        return Result.success(adminService.saveNotice(notice, SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "删除公告")
    @DeleteMapping("/notices/{id}")
    public Result<Void> deleteNotice(@PathVariable Long id) {
        adminService.deleteNotice(id);
        return Result.success();
    }

    // 以下接口在 SecurityConfig 中严格限制为 ROLE_SUPER_ADMIN / ROLE_ADMIN
    @Operation(summary = "用户列表（仅管理员）")
    @GetMapping("/users")
    public Result<PageResult<Map<String, Object>>> listUsers(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        return Result.success(adminService.listUsers(page, size, keyword));
    }

    @Operation(summary = "查看用户全景详情与审计记录（仅管理员）")
    @GetMapping("/users/{id}/detail")
    public Result<Map<String, Object>> getUserDetail(@PathVariable Long id) {
        return Result.success(adminService.getUserDetail(id));
    }

    @Operation(summary = "后台直接新建用户账号（仅管理员，任命系统管理员需超级管理员）")
    @PostMapping("/users")
    public Result<Map<String, Object>> createUser(@RequestBody Map<String, String> body) {
        return Result.success(adminService.createUserByAdmin(body, SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "启停用户账号（仅管理员，严禁越权）")
    @PutMapping("/users/{id}/status")
    public Result<Void> updateUserStatus(@PathVariable Long id, @RequestParam Integer status) {
        adminService.updateUserStatus(id, status, SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "分配用户角色（仅管理员，任命/撤销系统管理员仅限超级管理员）")
    @PutMapping("/users/{id}/roles")
    public Result<Void> updateUserRoles(@PathVariable Long id, @RequestBody List<String> roleCodes) {
        adminService.updateUserRoles(id, roleCodes, SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "一键重置用户密码并撤销其旧登录会话（仅管理员）")
    @PutMapping("/users/{id}/password")
    public Result<Void> resetUserPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        adminService.resetUserPassword(id, body.get("newPassword"), SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "强制踢用户下线，立即吊销其全部在线 JWT（仅管理员）")
    @PostMapping("/users/{id}/force-logout")
    public Result<Void> forceLogoutUser(@PathVariable Long id) {
        adminService.forceLogoutUser(id, SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "一键解除用户密码错误锁定（仅管理员）")
    @PostMapping("/users/{id}/unlock")
    public Result<Void> unlockUserLogin(@PathVariable Long id) {
        adminService.unlockUserLogin(id, SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "后台编辑用户资料（仅管理员）")
    @PutMapping("/users/{id}/profile")
    public Result<Void> updateUserProfile(@PathVariable Long id, @RequestBody Map<String, String> body) {
        adminService.updateUserProfileByAdmin(id, body, SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "删除用户账号（仅管理员，严禁越权）")
    @DeleteMapping("/users/{id}")
    public Result<Void> deleteUser(@PathVariable Long id) {
        adminService.deleteUser(id, SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "查询操作审计日志（仅管理员）")
    @GetMapping("/audit-logs")
    public Result<PageResult<AuditLog>> listAuditLogs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(adminService.listAuditLogs(page, size));
    }

    @Operation(summary = "查看脱敏系统参数（仅管理员）")
    @GetMapping("/configs")
    public Result<List<SysConfig>> listConfigs() {
        return Result.success(adminService.listConfigsMasked());
    }

    @Operation(summary = "更新系统参数（仅管理员）")
    @PutMapping("/configs")
    public Result<Void> updateConfig(@RequestBody Map<String, String> body) {
        adminService.updateConfig(body.get("configKey"), body.get("configValue"), SecurityUtils.getCurrentUserId());
        return Result.success();
    }

    @Operation(summary = "获取 AI 模型列表（仅管理员，API Key 脱敏）")
    @GetMapping("/ai/models")
    public Result<List<AiModelConfig>> listAiModels() {
        return Result.success(adminAiService.listModelsMasked());
    }

    @Operation(summary = "新增 AI 模型配置（仅管理员）")
    @PostMapping("/ai/models")
    public Result<AiModelConfig> createAiModel(@RequestBody AiModelConfig req) {
        return Result.success(adminAiService.saveModel(null, req));
    }

    @Operation(summary = "编辑 AI 模型配置（仅管理员）")
    @PutMapping("/ai/models/{id}")
    public Result<AiModelConfig> updateAiModel(@PathVariable Long id, @RequestBody AiModelConfig req) {
        return Result.success(adminAiService.saveModel(id, req));
    }

    @Operation(summary = "删除 AI 模型配置（仅管理员）")
    @DeleteMapping("/ai/models/{id}")
    public Result<Void> deleteAiModel(@PathVariable Long id) {
        adminAiService.deleteModel(id);
        return Result.success();
    }

    @Operation(summary = "获取所有 AI Agent 策略与数据库授权配置（仅管理员）")
    @GetMapping("/ai/agents")
    public Result<List<AiAgentPolicy>> listAiAgents() {
        return Result.success(adminAiService.listAgents());
    }

    @Operation(summary = "更新指定 AI Agent 角色权限与可访问数据库（仅管理员）")
    @PutMapping("/ai/agents/{agentCode}")
    public Result<AiAgentPolicy> updateAiAgent(@PathVariable String agentCode, @RequestBody AiAgentPolicy req) {
        return Result.success(adminAiService.updateAgentPolicy(agentCode, req));
    }

    @Operation(summary = "获取可授予 AI Agent 的平台数据库目录（仅管理员）")
    @GetMapping("/ai/databases")
    public Result<List<Map<String, Object>>> listAiDatabases() {
        return Result.success(adminAiService.listDatabaseCatalog());
    }

    @Operation(summary = "获取 AI 请求次数与 Token 用量统计（仅管理员）")
    @GetMapping("/ai/usage")
    public Result<Map<String, Object>> getAiUsage(@RequestParam(defaultValue = "7") int days) {
        return Result.success(adminAiService.getUsageStats(days));
    }
}
