package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.model.PickupBlackout;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PickupBlackoutMapper extends BaseMapper<PickupBlackout> {

    List<PickupBlackout> selectByLocationId(@Param("locationId") long locationId);

    List<PickupBlackout> selectByLocationAndDateRange(
            @Param("locationId") long locationId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    PickupBlackout selectByLocationAndDate(
            @Param("locationId") long locationId,
            @Param("blackoutDate") LocalDate blackoutDate);

    int deleteByIdAndLocationId(@Param("id") long id, @Param("locationId") long locationId);
}
