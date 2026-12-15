package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.model.PickupSlotRule;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PickupSlotRuleMapper extends BaseMapper<PickupSlotRule> {

    List<PickupSlotRule> selectByLocationId(@Param("locationId") long locationId);

    int deleteByLocationId(@Param("locationId") long locationId);
}
