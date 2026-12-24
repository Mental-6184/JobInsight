package com.jobinsight.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
@Builder
public class StatsDashboardVO {
    private StatsOverviewVO overview;
    private List<Map<String, Object>> cityTop15;
    private List<Map<String, Object>> citySalaryTop;
    private List<Map<String, Object>> categoryDistribution;
    private List<Map<String, Object>> companyTypeDistribution;
    private List<Map<String, Object>> batchDistribution;
    private List<Map<String, Object>> educationDistribution;
    private List<Map<String, Object>> salaryDistribution;
    private Map<String, Object> salaryUnparsedSummary;
    private List<Map<String, Object>> skillWordCloud;
    private List<Map<String, Object>> dailyTrend;
    private List<Map<String, Object>> topIndustries;
    private List<Map<String, Object>> topHighlights;
}
