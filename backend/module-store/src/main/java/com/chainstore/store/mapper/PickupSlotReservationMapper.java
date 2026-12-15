package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.model.PickupSlotReservation;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PickupSlotReservationMapper extends BaseMapper<PickupSlotReservation> {

    PickupSlotReservation selectByBizNo(@Param("bizNo") String bizNo);

    int markReleasedIfReserved(@Param("id") long id, @Param("updatedAt") LocalDateTime updatedAt);
}
