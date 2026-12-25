package com.jobinsight.service.etl;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JobCleanUtilTest {

    @Test
    void parseSalaryShouldHandleMonthlyWithBonusMonths() {
        JobCleanUtil.SalaryResult res = JobCleanUtil.parseSalary("15k-25k·14薪");
        assertEquals("PARSED", res.parseStatus());
        assertEquals(17500, res.minMonthly());
        assertEquals(29167, res.maxMonthly());
    }

    @Test
    void parseSalaryShouldMarkDailyAndNegotiableSeparately() {
        assertEquals("DAILY", JobCleanUtil.parseSalary("300元/天").parseStatus());
        assertEquals("DAILY", JobCleanUtil.parseSalary("200-300/日").parseStatus());
        assertEquals("NEGOTIABLE", JobCleanUtil.parseSalary("薪资面议").parseStatus());
        assertEquals("NEGOTIABLE", JobCleanUtil.parseSalary("薪酬保密").parseStatus());
    }

    @Test
    void parseSalaryShouldHandleDiverseChineseFormats() {
        JobCleanUtil.SalaryResult yuan = JobCleanUtil.parseSalary("8,000—12,000元/月");
        assertEquals("PARSED", yuan.parseStatus());
        assertEquals(8000, yuan.minMonthly());
        assertEquals(12000, yuan.maxMonthly());

        JobCleanUtil.SalaryResult mixed = JobCleanUtil.parseSalary("8千～1.2万/月");
        assertEquals("PARSED", mixed.parseStatus());
        assertEquals(8000, mixed.minMonthly());
        assertEquals(12000, mixed.maxMonthly());

        JobCleanUtil.SalaryResult annual = JobCleanUtil.parseSalary("年包 24W");
        assertEquals("PARSED", annual.parseStatus());
        assertEquals("YEAR", annual.period());
        assertEquals(20000, annual.minMonthly());

        JobCleanUtil.SalaryResult annualRange = JobCleanUtil.parseSalary("18-30w/年");
        assertEquals("PARSED", annualRange.parseStatus());
        assertEquals(15000, annualRange.minMonthly());
        assertEquals(25000, annualRange.maxMonthly());

        // Avoid mis-parsing years of experience
        assertEquals("UNKNOWN", JobCleanUtil.parseSalary("1-3年经验").parseStatus());

        // Fallback extraction from JD text
        JobCleanUtil.SalaryResult fb = JobCleanUtil.parseSalaryFromFallback(
                "", "岗位福利：五险一金，参考薪资：12k-18k/月，双休", "");
        assertEquals("PARSED", fb.parseStatus());
        assertEquals(12000, fb.minMonthly());
        assertEquals(18000, fb.maxMonthly());
    }

    @Test
    void normalizeLocationAndExtractSkillsShouldWork() {
        JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation("山西省太原市小店区");
        assertEquals("山西省", loc.province());
        assertEquals("太原", loc.city());

        List<String> skills = JobCleanUtil.extractSkillsRuleBased(
                "Java后端研发工程师", "熟悉 Spring Boot、MySQL、Redis 与 Docker 部署。");
        assertTrue(skills.contains("Java"));
        assertTrue(skills.contains("Spring Boot"));
        assertTrue(skills.contains("MySQL"));
        assertTrue(skills.contains("Redis"));
    }

    @Test
    void idempotentKeyShouldBeDeterministic() {
        String k1 = JobCleanUtil.buildIdempotentKey("CSV", "1001", "testco", "Java", "北京", "2026秋招");
        String k2 = JobCleanUtil.buildIdempotentKey("CSV", "1001", "testco", "Java", "北京", "2026秋招");
        assertEquals(k1, k2);
    }
}
