package com.jobinsight.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobinsight.entity.JobApplication;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface JobApplicationMapper extends BaseMapper<JobApplication> {
}
