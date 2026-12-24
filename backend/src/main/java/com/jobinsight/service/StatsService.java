package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.Job;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.mapper.StatsMapper;
import com.jobinsight.vo.StatsDashboardVO;
import com.jobinsight.vo.StatsOverviewVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class StatsService {

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final StatsMapper statsMapper;

    public StatsOverviewVO getOverview() {
        long totalJobs = nullToZero(jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getAuditStatus, "APPROVED")));
        long activeJobs = nullToZero(jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getAuditStatus, "APPROVED")
                .eq(Job::getStatus, "ACTIVE")));
        long totalCompanies = nullToZero(companyMapper.selectCount(null));
        long validGeoJobs = nullToZero(jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getAuditStatus, "APPROVED")
                .eq(Job::getGeoStatus, "SUCCESS")));
        long parsedSalaryJobs = nullToZero(jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getAuditStatus, "APPROVED")
                .eq(Job::getSalaryParseStatus, "PARSED")));
        long todayNew = nullToZero(jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                .eq(Job::getAuditStatus, "APPROVED")
                .ge(Job::getFirstSeenAt, LocalDate.now().atStartOfDay())));
        long totalCities = jobMapper.selectObjs(new LambdaQueryWrapper<Job>()
                .select(Job::getCity)
                .eq(Job::getAuditStatus, "APPROVED")
                .isNotNull(Job::getCity)
                .groupBy(Job::getCity)).size();

        return StatsOverviewVO.builder()
                .totalJobs(totalJobs)
                .activeJobs(activeJobs)
                .totalCompanies(totalCompanies)
                .totalCities(totalCities)
                .todayNewJobs(todayNew)
                .validGeoJobs(validGeoJobs)
                .parsedSalaryJobs(parsedSalaryJobs)
                .dataUpdatedAt(LocalDateTime.now())
                .sampleNote("统计数据均实时聚合自平台数据库真实记录；日薪、面议及未标注薪资岗位单独计数，不计入月薪区间分母。")
                .build();
    }

    public List<Map<String, Object>> getCompanyLocationShowcase(int limit) {
        int safeLimit = Math.min(Math.max(limit, 10), 80);
        List<Map<String, Object>> raw = statsMapper.selectCompanyLocationShowcase(240);
        // 优先确保不同城市轮换出现，避免连续多家公司都在同一城市
        List<Map<String, Object>> diverse = new ArrayList<>();
        Set<String> seenCities = new HashSet<>();
        List<Map<String, Object>> remainder = new ArrayList<>();
        for (Map<String, Object> item : raw) {
            String city = Objects.toString(item.get("city"), "");
            if (StringUtils.hasText(city) && seenCities.add(city)) {
                diverse.add(item);
            } else {
                remainder.add(item);
            }
        }
        for (Map<String, Object> item : remainder) {
            if (diverse.size() >= safeLimit) break;
            diverse.add(item);
        }
        return diverse.size() > safeLimit ? diverse.subList(0, safeLimit) : diverse;
    }

    public StatsDashboardVO getDashboard() {
        StatsOverviewVO overview = getOverview();
        Map<String, Object> buckets = statsMapper.selectSalaryBuckets();

        List<Map<String, Object>> salaryDist = new ArrayList<>();
        salaryDist.add(kv("10K以下", toLong(buckets == null ? null : buckets.get("lt10k"))));
        salaryDist.add(kv("10K-15K", toLong(buckets == null ? null : buckets.get("s10to15k"))));
        salaryDist.add(kv("15K-20K", toLong(buckets == null ? null : buckets.get("s15to20k"))));
        salaryDist.add(kv("20K-30K", toLong(buckets == null ? null : buckets.get("s20to30k"))));
        salaryDist.add(kv("30K以上", toLong(buckets == null ? null : buckets.get("gt30k"))));

        Map<String, Object> unparsed = new LinkedHashMap<>();
        unparsed.put("dailyCount", toLong(buckets == null ? null : buckets.get("dailyCount")));
        unparsed.put("negotiableCount", toLong(buckets == null ? null : buckets.get("negotiableCount")));
        unparsed.put("unknownCount", toLong(buckets == null ? null : buckets.get("unknownCount")));

        return StatsDashboardVO.builder()
                .overview(overview)
                .cityTop15(statsMapper.selectCityTop(15))
                .citySalaryTop(statsMapper.selectCitySalaryTop(12))
                .categoryDistribution(statsMapper.selectCategoryDist())
                .companyTypeDistribution(statsMapper.selectCompanyTypeDist())
                .batchDistribution(statsMapper.selectBatchDist())
                .educationDistribution(statsMapper.selectEducationDist())
                .salaryDistribution(salaryDist)
                .salaryUnparsedSummary(unparsed)
                .skillWordCloud(statsMapper.selectSkillWordCloud(30))
                .dailyTrend(statsMapper.selectDailyTrend())
                .topIndustries(statsMapper.selectTopIndustries())
                .topHighlights(aggregateHighlights())
                .build();
    }

    private List<Map<String, Object>> aggregateHighlights() {
        List<String> rows = statsMapper.selectRecentHighlights();
        Map<String, Long> counts = new HashMap<>();
        for (String r : rows) {
            if (r == null) continue;
            for (String token : r.split("[,，、/\\s]+")) {
                String t = token.trim();
                if (t.length() >= 2 && t.length() <= 16) {
                    counts.merge(t, 1L, Long::sum);
                }
            }
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(10)
                .map(e -> kv(e.getKey(), e.getValue()))
                .toList();
    }

    private Map<String, Object> kv(String name, long value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("value", value);
        return m;
    }

    private long nullToZero(Long v) {
        return v == null ? 0L : v;
    }

    private long toLong(Object v) {
        if (v instanceof Number n) return n.longValue();
        return 0L;
    }
}
