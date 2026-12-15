package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.model.PickupSlotBooking;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PickupSlotBookingMapper extends BaseMapper<PickupSlotBooking> {

    List<PickupSlotBooking> selectByLocationAndDateRange(
            @Param("locationId") long locationId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    PickupSlotBooking selectBySlot(
            @Param("locationId") long locationId,
            @Param("slotDate") LocalDate slotDate,
            @Param("slotStart") LocalTime slotStart);

    int upsertInitial(
            @Param("id") long id,
            @Param("locationId") long locationId,
            @Param("slotDate") LocalDate slotDate,
            @Param("slotStart") LocalTime slotStart,
            @Param("capacity") int capacity,
            @Param("now") LocalDateTime now);

    int incrementBookedIfAvailable(
            @Param("locationId") long locationId,
            @Param("slotDate") LocalDate slotDate,
            @Param("slotStart") LocalTime slotStart,
            @Param("updatedAt") LocalDateTime updatedAt);

    int decrementBookedIfPositive(
            @Param("locationId") long locationId,
            @Param("slotDate") LocalDate slotDate,
            @Param("slotStart") LocalTime slotStart,
            @Param("updatedAt") LocalDateTime updatedAt);
}
