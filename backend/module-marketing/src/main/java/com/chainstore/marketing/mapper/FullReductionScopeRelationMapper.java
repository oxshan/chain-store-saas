package com.chainstore.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.marketing.model.FullReductionScopeRelation;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FullReductionScopeRelationMapper extends BaseMapper<FullReductionScopeRelation> {

    List<FullReductionScopeRelation> selectByActivityId(@Param("activityId") long activityId);

    List<FullReductionScopeRelation> selectByActivityIds(@Param("activityIds") Collection<Long> activityIds);

    int deleteByActivityId(@Param("activityId") long activityId);
}
