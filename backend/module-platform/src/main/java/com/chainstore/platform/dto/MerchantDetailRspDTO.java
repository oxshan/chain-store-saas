package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户详情响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantDetailRspDTO {

    private Long id;
    private String name;
    private String shopCode;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private boolean inventoryModeLocked;
    private boolean expressEnabled;
    private boolean pickupEnabled;
    private Long planId;
    private String planName;
    private Integer maxStores;
    private Integer maxProducts;
    private LocalDateTime planExpireAt;
    private boolean planExpired;
    private MerchantStatus status;
    private String wxSubMchid;
    private Long applicationId;
    private LocalDateTime createdAt;
    private MerchantUsageRspDTO usage;
    private List<AuditLogRspDTO> auditLogs;
}
