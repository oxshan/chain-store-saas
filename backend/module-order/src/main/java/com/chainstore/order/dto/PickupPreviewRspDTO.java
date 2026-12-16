package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 自提核销预览响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupPreviewRspDTO {

    private Long pickupCodeId;
    private String code;
    private String pickupCodeStatus;
    private Long shopOrderId;
    private String shopOrderNo;
    private OrderStatus orderStatus;
    private Long pickupLocationId;
    private String pickupLocationName;
    private LocalDate pickupDate;
    private LocalTime pickupSlotStart;
    private LocalTime pickupSlotEnd;
    private boolean outsidePickupSlot;
    private String outsidePickupSlotTip;
    private String customerNickname;
    private String customerMaskedPhone;
    private Long goodsAmount;
    private Long promotionAmount;
    private Long pointsAmount;
    private Long payAmount;
    private String buyerRemark;
    private LocalDateTime verifiedAt;
    private Long verifiedBy;
    private List<PickupOrderItemRspDTO> items;
}
