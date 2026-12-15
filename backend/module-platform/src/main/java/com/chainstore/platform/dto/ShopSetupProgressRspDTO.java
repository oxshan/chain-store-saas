package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.enums.ShopSetupStepCode;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 开店初始化引导进度响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupProgressRspDTO {

    private Long merchantId;
    private String shopCode;
    private String shopName;
    private String logoKey;
    private String logoUrl;
    private boolean storageEnabled;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private boolean inventoryModeLocked;
    private boolean expressEnabled;
    private boolean pickupEnabled;
    private Integer activeStoreCount;
    private boolean hasHqWarehouse;
    private ShopSetupStoreSummaryRspDTO primaryStore;
    private Integer freightTemplateCount;
    /** 是否已完成全部必需步骤（完成后 C 端自动解除「店铺筹备中」）。 */
    private boolean completed;
    private Integer completedStepCount;
    private Integer totalStepCount;
    /** 当前待完成的第一个必需步骤；全部完成时为 null。 */
    private ShopSetupStepCode currentStep;
    private List<ShopSetupStepRspDTO> steps;
}
