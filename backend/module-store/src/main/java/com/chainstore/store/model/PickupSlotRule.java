package com.chainstore.store.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 自提时段规则。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("store_pickup_slot_rule")
public class PickupSlotRule extends MerchantEntity {

    private Long locationId;
    /** 逗号分隔 1..7（1=周一） */
    private String weekdays;
    private LocalTime startTime;
    private LocalTime endTime;
    private Integer slotMinutes;
    private Integer capacityPerSlot;
}
