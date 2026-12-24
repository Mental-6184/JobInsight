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
        assertEquals("NEGOTIABLE", JobCleanUtil.parseSalary("薪资面议").parseStatus());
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
