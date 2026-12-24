package com.jobinsight.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class JobFilterOptionsVO {
    private List<String> cities;
    private List<String> industries;
    private List<String> categories;
    private List<String> educations;
    private List<String> recruitBatches;
    private List<String> topSkills;
}
