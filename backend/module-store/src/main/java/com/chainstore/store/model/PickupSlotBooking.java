package com.chainstore.store.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 自提时段占用计数（防超约）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("store_pickup_slot_booking")
public class PickupSlotBooking extends MerchantEntity {

    private Long locationId;
    private LocalDate slotDate;
    private LocalTime slotStart;
    private Integer capacity;
    private Integer booked;
}
