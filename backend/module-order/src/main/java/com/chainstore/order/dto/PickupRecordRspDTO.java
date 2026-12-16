package com.chainstore.order.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 已核销记录列表项。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupRecordRspDTO {

    private Long pickupCodeId;
    private String code;
    private Long shopOrderId;
    private String shopOrderNo;
    private Long pickupLocationId;
    private String pickupLocationName;
    private String customerNickname;
    private String customerMaskedPhone;
    private String itemSummary;
    private Integer totalQuantity;
    private Long payAmount;
    private LocalDateTime verifiedAt;
    private Long verifiedBy;
}
