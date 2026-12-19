package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户列表项响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantListItemRspDTO {

    private Long id;
    private String name;
    private String shopCode;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private Long planId;
    private String planName;
    private LocalDateTime planExpireAt;
    /** 套餐是否已到期。 */
    private boolean planExpired;
    private MerchantStatus status;
    private LocalDateTime createdAt;
}
