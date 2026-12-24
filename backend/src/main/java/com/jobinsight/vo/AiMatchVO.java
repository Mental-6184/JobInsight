package com.jobinsight.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class AiMatchVO {
    private Long jobId;
    private String jobTitle;
    private String companyName;
    private int totalScore;
    private int skillScore;
    private int educationScore;
    private int cityScore;
    private int salaryScore;
    private List<String> matchedSkills;
    private List<String> missingSkills;
    private List<String> strengths;
    private List<String> gaps;
    private List<String> suggestions;
    private boolean aiAvailable;
    private String disclaimer;
}
