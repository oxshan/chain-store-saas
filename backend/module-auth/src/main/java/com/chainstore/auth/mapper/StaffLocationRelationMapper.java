package com.chainstore.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.auth.model.StaffLocationRelation;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StaffLocationRelationMapper extends BaseMapper<StaffLocationRelation> {

    List<Long> selectLocationIdsByStaffId(@Param("staffId") long staffId);

    /** @param staffIds 非空 */
    List<StaffLocationRelation> selectByStaffIds(@Param("staffIds") Collection<Long> staffIds);

    int deleteByStaffId(@Param("staffId") long staffId);
}
