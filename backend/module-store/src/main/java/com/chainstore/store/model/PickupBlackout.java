package com.chainstore.store.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDate;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 自提不可预约日期（店休日、设备维护等）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("store_pickup_blackout")
public class PickupBlackout extends MerchantEntity {

    private Long locationId;
    private LocalDate blackoutDate;
    private String reason;
}
