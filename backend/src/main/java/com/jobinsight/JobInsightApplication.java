package com.jobinsight;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * JobInsight（职析）校招岗位信息聚合与就业分析系统启动类
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
@MapperScan("com.jobinsight.mapper")
public class JobInsightApplication {

    public static void main(String[] args) {
        SpringApplication.run(JobInsightApplication.class, args);
    }
}
