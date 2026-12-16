package com.chainstore.fulfillment.convert;

import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.model.PickupCode;

/** 核销码实体与 DTO 转换器。 */
public final class PickupCodeConvert {

    private PickupCodeConvert() {
    }

    public static PickupCodeDTO toDto(PickupCode entity) {
        if (entity == null) {
            return null;
        }
        return PickupCodeDTO.builder()
                .id(entity.getId())
                .shopOrderId(entity.getShopOrderId())
                .locationId(entity.getLocationId())
                .code(entity.getCode())
                .status(entity.getStatus() == null ? null : PickupCodeStatus.valueOf(entity.getStatus()))
                .verifiedBy(entity.getVerifiedBy())
                .verifiedAt(entity.getVerifiedAt())
                .createdAt(entity.getCreatedAt())
                .build();
    }
}
