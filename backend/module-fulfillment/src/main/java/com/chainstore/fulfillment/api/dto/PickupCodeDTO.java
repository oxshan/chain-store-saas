package com.chainstore.fulfillment.api.dto;

import com.chainstore.fulfillment.api.PickupCodeStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 自提核销码跨模块传输对象。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PickupCodeDTO {

    private Long id;
    private Long shopOrderId;
    private Long locationId;
    private String code;
    private PickupCodeStatus status;
    private Long verifiedBy;
    private LocalDateTime verifiedAt;
    private LocalDateTime createdAt;
}
