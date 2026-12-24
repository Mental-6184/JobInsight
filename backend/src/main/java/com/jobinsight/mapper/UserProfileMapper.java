package com.jobinsight.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobinsight.entity.UserProfile;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserProfileMapper extends BaseMapper<UserProfile> {
}
