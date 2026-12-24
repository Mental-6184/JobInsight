package com.jobinsight.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobinsight.entity.JobSkill;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface JobSkillMapper extends BaseMapper<JobSkill> {

    @Select("SELECT skill_name FROM job_skill WHERE job_id = #{jobId} ORDER BY is_required DESC, id ASC")
    List<String> selectSkillNamesByJobId(@Param("jobId") Long jobId);

    @Select("SELECT skill_name FROM job_skill GROUP BY skill_name ORDER BY COUNT(*) DESC LIMIT #{limit}")
    List<String> selectTopSkills(@Param("limit") int limit);
}
