package com.jobinsight.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.dto.JobQueryDTO;
import com.jobinsight.entity.Job;
import com.jobinsight.vo.JobVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface JobMapper extends BaseMapper<Job> {

    IPage<JobVO> selectJobPage(Page<JobVO> page, @Param("q") JobQueryDTO query);
}
