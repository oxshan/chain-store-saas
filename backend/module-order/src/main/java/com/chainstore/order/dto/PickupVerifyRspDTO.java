package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 自提核销结果响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupVerifyRspDTO {

    private Long shopOrderId;
    private String shopOrderNo;
    private String code;
    private OrderStatus orderStatus;
    private Long pickupLocationId;
    private String pickupLocationName;
    private LocalDateTime verifiedAt;
    private Long verifiedBy;
    private boolean outsidePickupSlot;
    private String outsidePickupSlotTip;
}
