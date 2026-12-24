package com.jobinsight.dto;

import lombok.Data;

import java.util.List;

@Data
public class AiMatchRequest {
    private List<String> skills;
    private String education;
    private String targetCity;
    private Integer expectedSalaryMin;
}
