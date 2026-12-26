package com.jobinsight.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobinsight.entity.CommunityPost;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CommunityPostMapper extends BaseMapper<CommunityPost> {
    @Update("UPDATE community_post SET like_count = GREATEST(0, like_count + #{delta}) WHERE id = #{id}")
    int adjustLikeCount(@Param("id") Long id, @Param("delta") int delta);

    @Update("UPDATE community_post SET comment_count = GREATEST(0, comment_count + #{delta}) WHERE id = #{id}")
    int adjustCommentCount(@Param("id") Long id, @Param("delta") int delta);
}
