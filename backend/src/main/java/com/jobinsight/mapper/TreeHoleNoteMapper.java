package com.jobinsight.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jobinsight.entity.TreeHoleNote;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface TreeHoleNoteMapper extends BaseMapper<TreeHoleNote> {

    @Update("UPDATE tree_hole_note SET hug_count = hug_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementHug(@Param("id") Long id);

    @Update("UPDATE tree_hole_note SET empathy_count = empathy_count + 1 WHERE id = #{id} AND deleted = 0")
    int incrementEmpathy(@Param("id") Long id);
}
