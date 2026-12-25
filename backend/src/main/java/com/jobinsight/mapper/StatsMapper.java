package com.jobinsight.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface StatsMapper {

    @Select("SELECT city AS name, COUNT(*) AS value FROM job " +
            "WHERE deleted = 0 AND audit_status = 'APPROVED' AND city IS NOT NULL AND city != '' " +
            "GROUP BY city ORDER BY value DESC LIMIT #{limit}")
    List<Map<String, Object>> selectCityTop(@Param("limit") int limit);

    @Select("SELECT city AS name, COUNT(*) AS jobCount, " +
            "ROUND(AVG(CASE WHEN salary_parse_status = 'PARSED' THEN (salary_min + salary_max) / 2 ELSE NULL END)) AS avgSalary, " +
            "SUM(CASE WHEN salary_parse_status = 'PARSED' THEN 1 ELSE 0 END) AS parsedCount " +
            "FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND city IS NOT NULL AND city != '' AND city != '全国' " +
            "GROUP BY city HAVING parsedCount > 0 ORDER BY parsedCount DESC, avgSalary DESC LIMIT #{limit}")
    List<Map<String, Object>> selectCitySalaryTop(@Param("limit") int limit);

    @Select("SELECT COALESCE(NULLIF(category, ''), '未分类') AS name, COUNT(*) AS value FROM job " +
            "WHERE deleted = 0 AND audit_status = 'APPROVED' " +
            "GROUP BY COALESCE(NULLIF(category, ''), '未分类') ORDER BY value DESC")
    List<Map<String, Object>> selectCategoryDist();

    @Select("SELECT COALESCE(NULLIF(c.company_type, ''), '其他单位') AS name, COUNT(*) AS value, " +
            "ROUND(AVG(CASE WHEN j.salary_parse_status = 'PARSED' THEN (j.salary_min + j.salary_max) / 2 ELSE NULL END)) AS avgSalary " +
            "FROM job j INNER JOIN company c ON j.company_id = c.id AND c.deleted = 0 " +
            "WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' " +
            "GROUP BY COALESCE(NULLIF(c.company_type, ''), '其他单位') ORDER BY value DESC")
    List<Map<String, Object>> selectCompanyTypeDist();

    @Select("SELECT COALESCE(NULLIF(recruit_batch, ''), '常规校招') AS name, COUNT(*) AS value FROM job " +
            "WHERE deleted = 0 AND audit_status = 'APPROVED' " +
            "GROUP BY COALESCE(NULLIF(recruit_batch, ''), '常规校招') ORDER BY value DESC LIMIT 10")
    List<Map<String, Object>> selectBatchDist();

    @Select("SELECT COALESCE(NULLIF(education_req, ''), '未注明') AS name, COUNT(*) AS value FROM job " +
            "WHERE deleted = 0 AND audit_status = 'APPROVED' " +
            "GROUP BY COALESCE(NULLIF(education_req, ''), '未注明') ORDER BY value DESC")
    List<Map<String, Object>> selectEducationDist();

    @Select("SELECT c.industry AS name, COUNT(*) AS value FROM job j " +
            "INNER JOIN company c ON j.company_id = c.id AND c.deleted = 0 " +
            "WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' AND c.industry IS NOT NULL AND c.industry != '' " +
            "GROUP BY c.industry ORDER BY value DESC LIMIT 10")
    List<Map<String, Object>> selectTopIndustries();

    @Select("SELECT js.skill_name AS name, COUNT(*) AS value FROM job_skill js " +
            "INNER JOIN job j ON js.job_id = j.id " +
            "WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' " +
            "GROUP BY js.skill_name ORDER BY value DESC LIMIT #{limit}")
    List<Map<String, Object>> selectSkillWordCloud(@Param("limit") int limit);

    @Select("SELECT DATE_FORMAT(COALESCE(publish_date, DATE(first_seen_at)), '%Y-%m-%d') AS date, COUNT(*) AS count FROM job " +
            "WHERE deleted = 0 AND audit_status = 'APPROVED' AND COALESCE(publish_date, DATE(first_seen_at)) >= DATE_SUB(CURDATE(), INTERVAL 30 DAY) " +
            "GROUP BY DATE_FORMAT(COALESCE(publish_date, DATE(first_seen_at)), '%Y-%m-%d') ORDER BY date ASC")
    List<Map<String, Object>> selectDailyTrend();

    @Select("SELECT " +
            "SUM(CASE WHEN salary_parse_status = 'PARSED' AND salary_max < 10000 THEN 1 ELSE 0 END) AS lt10k, " +
            "SUM(CASE WHEN salary_parse_status = 'PARSED' AND salary_max >= 10000 AND salary_max < 15000 THEN 1 ELSE 0 END) AS s10to15k, " +
            "SUM(CASE WHEN salary_parse_status = 'PARSED' AND salary_max >= 15000 AND salary_max < 20000 THEN 1 ELSE 0 END) AS s15to20k, " +
            "SUM(CASE WHEN salary_parse_status = 'PARSED' AND salary_max >= 20000 AND salary_max < 30000 THEN 1 ELSE 0 END) AS s20to30k, " +
            "SUM(CASE WHEN salary_parse_status = 'PARSED' AND salary_max >= 30000 THEN 1 ELSE 0 END) AS gt30k, " +
            "SUM(CASE WHEN salary_parse_status = 'DAILY' THEN 1 ELSE 0 END) AS dailyCount, " +
            "SUM(CASE WHEN salary_parse_status = 'NEGOTIABLE' THEN 1 ELSE 0 END) AS negotiableCount, " +
            "SUM(CASE WHEN salary_parse_status = 'UNKNOWN' THEN 1 ELSE 0 END) AS unknownCount " +
            "FROM job WHERE deleted = 0 AND audit_status = 'APPROVED'")
    Map<String, Object> selectSalaryBuckets();

    @Select("SELECT c.id AS companyId, c.name AS companyName, c.company_type AS companyType, c.industry AS industry, " +
            "j.city AS city, j.province AS province, j.lng AS lng, j.lat AS lat, COUNT(*) AS activeJobCount " +
            "FROM job j INNER JOIN company c ON j.company_id = c.id AND c.deleted = 0 " +
            "WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' AND j.status = 'ACTIVE' " +
            "AND j.lng IS NOT NULL AND j.lat IS NOT NULL AND j.city IS NOT NULL AND j.city != '全国' " +
            "GROUP BY c.id, c.name, c.company_type, c.industry, j.city, j.province, j.lng, j.lat " +
            "ORDER BY activeJobCount DESC LIMIT #{limit}")
    List<Map<String, Object>> selectCompanyLocationShowcase(@Param("limit") int limit);

    @Select("SELECT highlights FROM job WHERE deleted = 0 AND audit_status = 'APPROVED' AND highlights IS NOT NULL AND highlights != '' LIMIT 2000")
    List<String> selectRecentHighlights();
}
