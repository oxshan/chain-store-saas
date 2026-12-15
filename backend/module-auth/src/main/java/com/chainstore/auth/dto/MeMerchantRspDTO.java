package com.chainstore.auth.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MeMerchantRspDTO {

    private Long id;
    private String shopCode;
    private String name;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private MerchantStatus status;
    private LocalDateTime planExpireAt;
    @Schema(description = "套餐已到期：后台可用，C 端暂停营业，提示续期")
    private boolean planExpired;
}