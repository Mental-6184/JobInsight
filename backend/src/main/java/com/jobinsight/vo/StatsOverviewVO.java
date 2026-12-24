package com.jobinsight.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
@Builder
public class StatsOverviewVO {
    private long totalJobs;
    private long activeJobs;
    private long totalCompanies;
    private long totalCities;
    private long todayNewJobs;
    private long validGeoJobs;
    private long parsedSalaryJobs;
    private LocalDateTime dataUpdatedAt;
    private String sampleNote;
}
