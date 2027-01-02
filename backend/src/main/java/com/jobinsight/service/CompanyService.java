package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.common.PageResult;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.Job;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.vo.CompanyVO;
import com.jobinsight.vo.JobVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CompanyService {

    private static final String CACHE_CATEGORIES_KEY = "cache:companies:categories:v1";
    private static final String CACHE_LIST_PREFIX = "cache:companies:list:v1:";
    private static final long CATEGORIES_TTL_SECONDS = 300L;
    private static final long LIST_TTL_SECONDS = 120L;
    private static final int PREVIEW_JOBS_PER_COMPANY = 6;

    private final CompanyMapper companyMapper;
    private final JobMapper jobMapper;
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    public PageResult<CompanyVO> listCompanies(String keyword, String industry, String companyType, String city, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 50);
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : "";
        String ind = StringUtils.hasText(industry) ? industry.trim() : "";
        String ctType = StringUtils.hasText(companyType) ? companyType.trim() : "";
        String ct = StringUtils.hasText(city) ? city.trim() : "";

        String cacheKey = CACHE_LIST_PREFIX + hashKey(kw + "|" + ind + "|" + ctType + "|" + ct + "|" + safePage + "|" + safeSize);
        PageResult<CompanyVO> cached = readCache(cacheKey, new TypeReference<PageResult<CompanyVO>>() {});
        if (cached != null) {
            return cached;
        }

        LambdaQueryWrapper<Company> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(kw)) {
            wrapper.like(Company::getName, kw);
        }
        if (StringUtils.hasText(ind)) {
            wrapper.like(Company::getIndustry, ind);
        }
        if (StringUtils.hasText(ctType)) {
            wrapper.like(Company::getCompanyType, ctType);
        }
        if (StringUtils.hasText(ct)) {
            String likePattern = "%" + ct + "%";
            wrapper.and(w -> w.like(Company::getCity, ct)
                    .or().apply("id IN (SELECT DISTINCT company_id FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE' AND (deadline_date IS NULL OR deadline_date >= CURDATE()) AND city LIKE {0})", likePattern));
        }
        // 与全站有效在招口径对齐：仅展示有有效在招岗位的活跃企业
        wrapper.inSql(Company::getId,
                "SELECT DISTINCT company_id FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE' AND (deadline_date IS NULL OR deadline_date >= CURDATE())");
        wrapper.orderByDesc(Company::getUpdatedAt).orderByDesc(Company::getId);

        Page<Company> p = companyMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<Company> records = p.getRecords();
        Page<CompanyVO> voPage = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());

        if (!records.isEmpty()) {
            List<Long> companyIds = records.stream().map(Company::getId).toList();
            Map<Long, Long> activeCountMap = batchQueryActiveJobCounts(companyIds);
            Map<Long, List<JobVO>> previewJobsMap = batchQueryPreviewJobs(companyIds, records);

            voPage.setRecords(records.stream().map(c -> {
                CompanyVO vo = new CompanyVO();
                BeanUtils.copyProperties(c, vo);
                vo.setActiveJobCount(activeCountMap.getOrDefault(c.getId(), 0L));
                vo.setPreviewJobs(previewJobsMap.getOrDefault(c.getId(), List.of()));
                return vo;
            }).toList());
        } else {
            voPage.setRecords(List.of());
        }

        PageResult<CompanyVO> result = PageResult.of(voPage);
        writeCache(cacheKey, result, LIST_TTL_SECONDS);
        return result;
    }

    public List<Map<String, Object>> listIndustryStats() {
        List<Map<String, Object>> cached = readCache(CACHE_CATEGORIES_KEY, new TypeReference<List<Map<String, Object>>>() {});
        if (cached != null) {
            return cached;
        }
        List<Map<String, Object>> stats = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(c.industry, ''), '咨询/服务/综合') AS industry, COUNT(*) AS count " +
                        "FROM company c WHERE c.deleted = 0 " +
                        "AND c.id IN (SELECT DISTINCT company_id FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE' AND (deadline_date IS NULL OR deadline_date >= CURDATE())) " +
                        "GROUP BY COALESCE(NULLIF(c.industry, ''), '咨询/服务/综合') ORDER BY count DESC"
        );
        writeCache(CACHE_CATEGORIES_KEY, stats, CATEGORIES_TTL_SECONDS);
        return stats;
    }

    public CompanyVO getCompanyDetail(Long id) {
        Company company = companyMapper.selectById(id);
        if (company == null) {
            throw new BusinessException(404, "企业不存在");
        }
        CompanyVO vo = new CompanyVO();
        BeanUtils.copyProperties(company, vo);
        Long count = jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getCompanyId, company.getId())
                .eq(Job::getStatus, "ACTIVE")
                .eq(Job::getAuditStatus, "APPROVED"));
        vo.setActiveJobCount(count == null ? 0L : count);
        vo.setPreviewJobs(batchQueryPreviewJobs(List.of(company.getId()), List.of(company))
                .getOrDefault(company.getId(), List.of()));
        return vo;
    }

    /**
     * 批量统计本页企业在招岗位数（1 条 SQL 替代 N+1 查询）
     */
    private Map<Long, Long> batchQueryActiveJobCounts(List<Long> companyIds) {
        if (companyIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(companyIds.size(), "?"));
        String sql = "SELECT company_id, COUNT(*) AS cnt FROM job " +
                "WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE' " +
                "AND company_id IN (" + placeholders + ") GROUP BY company_id";
        Map<Long, Long> map = new HashMap<>(companyIds.size() * 2);
        jdbcTemplate.query(sql, rs -> {
            map.put(rs.getLong("company_id"), rs.getLong("cnt"));
        }, companyIds.toArray());
        return map;
    }

    /**
     * 使用 MySQL 8 窗口函数一次性抓取每家企业最新前 N 条在招岗位预览（1 条 SQL 替代前端 12 次 HTTP 请求）
     */
    private Map<Long, List<JobVO>> batchQueryPreviewJobs(List<Long> companyIds, List<Company> companies) {
        if (companyIds.isEmpty()) return Map.of();
        Map<Long, String> nameMap = companies.stream()
                .collect(Collectors.toMap(Company::getId, Company::getName, (a, b) -> a));

        String placeholders = String.join(",", Collections.nCopies(companyIds.size(), "?"));
        String sql = "SELECT id, company_id, title, city, salary_raw, education_req, recruit_batch, status, audit_status FROM (" +
                "  SELECT id, company_id, title, city, salary_raw, education_req, recruit_batch, status, audit_status, " +
                "         ROW_NUMBER() OVER (PARTITION BY company_id ORDER BY COALESCE(last_verified_at, updated_at) DESC, id DESC) AS rn " +
                "  FROM job " +
                "  WHERE deleted = 0 AND audit_status = 'APPROVED' AND status = 'ACTIVE' " +
                "    AND company_id IN (" + placeholders + ")" +
                ") t WHERE t.rn <= " + PREVIEW_JOBS_PER_COMPANY;

        Map<Long, List<JobVO>> grouped = new HashMap<>(companyIds.size() * 2);
        jdbcTemplate.query(sql, rs -> {
            long cid = rs.getLong("company_id");
            JobVO job = new JobVO();
            job.setId(rs.getLong("id"));
            job.setCompanyId(cid);
            job.setCompanyName(nameMap.getOrDefault(cid, ""));
            job.setTitle(rs.getString("title"));
            job.setCity(rs.getString("city"));
            job.setSalaryRaw(rs.getString("salary_raw"));
            job.setEducationReq(rs.getString("education_req"));
            job.setRecruitBatch(rs.getString("recruit_batch"));
            job.setStatus(rs.getString("status"));
            job.setAuditStatus(rs.getString("audit_status"));
            grouped.computeIfAbsent(cid, k -> new ArrayList<>()).add(job);
        }, companyIds.toArray());
        return grouped;
    }

    private <T> T readCache(String key, TypeReference<T> typeRef) {
        try {
            String raw = stringRedisTemplate.opsForValue().get(key);
            if (StringUtils.hasText(raw)) {
                return objectMapper.readValue(raw, typeRef);
            }
        } catch (Exception ignored) {
            // Redis 不可用或反序列化不兼容时平滑回源数据库
        }
        return null;
    }

    private void writeCache(String key, Object value, long ttlSeconds) {
        try {
            String json = objectMapper.writeValueAsString(value);
            stringRedisTemplate.opsForValue().set(key, json, ttlSeconds, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // 缓存写入失败不影响主查询返回
        }
    }

    private String hashKey(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
