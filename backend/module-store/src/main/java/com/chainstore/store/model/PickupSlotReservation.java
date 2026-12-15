package com.chainstore.store.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 自提时段预约记录（按 biz_no 幂等）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("store_pickup_slot_reservation")
public class PickupSlotReservation extends MerchantEntity {

    private Long locationId;
    private LocalDate slotDate;
    private LocalTime slotStart;
    private String bizNo;
    /** RESERVED / RELEASED */
    private String status;
}
