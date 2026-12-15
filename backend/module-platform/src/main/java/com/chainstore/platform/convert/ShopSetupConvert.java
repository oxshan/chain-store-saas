package com.chainstore.platform.convert;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.ShopSetupStoreSnapshot;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;
import com.chainstore.platform.dto.ShopSetupStepRspDTO;
import com.chainstore.platform.dto.ShopSetupStoreSummaryRspDTO;
import com.chainstore.platform.enums.ShopSetupStepCode;
import com.chainstore.platform.internal.Merchant;
import java.util.ArrayList;
import java.util.List;

/** 开店初始化引导进度组装与转换。 */
public final class ShopSetupConvert {

    private ShopSetupConvert() {
    }

    public static ShopSetupProgressRspDTO toProgress(
            Merchant merchant,
            String logoUrl,
            boolean storageEnabled,
            ShopSetupStoreSnapshot storeSnapshot,
            int freightTemplateCount) {
        boolean isChain = merchant.getBusinessMode() == BusinessMode.CHAIN;
        boolean inventoryLocked = Boolean.TRUE.equals(merchant.getInventoryModeLocked());
        boolean expressEnabled = Boolean.TRUE.equals(merchant.getExpressEnabled());
        boolean pickupEnabled = Boolean.TRUE.equals(merchant.getPickupEnabled());
        boolean hasShopName = merchant.getName() != null && !merchant.getName().isBlank();
        boolean sharedReady = merchant.getInventoryMode() != InventoryMode.SHARED || storeSnapshot.hasHqWarehouse();

        boolean businessInfoDone = hasShopName;
        boolean inventoryModeDone = !isChain || (inventoryLocked && sharedReady);
        boolean fulfillmentDone = expressEnabled || pickupEnabled;
        boolean storeDone = storeSnapshot.activeStoreCount() >= 1;
        boolean freightDone = !expressEnabled || freightTemplateCount >= 1;

        List<ShopSetupStepRspDTO> steps = new ArrayList<>(5);
        steps.add(ShopSetupStepRspDTO.builder()
                .code(ShopSetupStepCode.BUSINESS_INFO)
                .title("经营信息")
                .description("确认店铺名称与品牌 Logo（未配置对象存储时可跳过 Logo）")
                .applicable(true)
                .required(true)
                .completed(businessInfoDone)
                .summary(hasShopName ? merchant.getName() : "待填写店铺名称")
                .build());

        steps.add(ShopSetupStepRspDTO.builder()
                .code(ShopSetupStepCode.INVENTORY_MODE)
                .title("库存模式")
                .description("连锁商户选择共享库存或独立库存，确认后永久锁定")
                .applicable(isChain)
                .required(isChain)
                .completed(inventoryModeDone)
                .summary(inventorySummary(isChain, inventoryLocked, merchant.getInventoryMode(), storeSnapshot.hasHqWarehouse()))
                .build());

        steps.add(ShopSetupStepRspDTO.builder()
                .code(ShopSetupStepCode.FULFILLMENT)
                .title("履约方式")
                .description("开启快递发货或到店自提（至少开启一种）")
                .applicable(true)
                .required(true)
                .completed(fulfillmentDone)
                .summary(fulfillmentSummary(expressEnabled, pickupEnabled))
                .build());

        steps.add(ShopSetupStepRspDTO.builder()
                .code(ShopSetupStepCode.STORE)
                .title("门店设置")
                .description(isChain ? "连锁商户至少创建 1 家营业中门店" : "确认默认门店并补全地址、营业时间与自提时段")
                .applicable(true)
                .required(true)
                .completed(storeDone)
                .summary(storeSummary(isChain, storeSnapshot))
                .build());

        steps.add(ShopSetupStepRspDTO.builder()
                .code(ShopSetupStepCode.FREIGHT_TEMPLATE)
                .title("运费模板")
                .description("开启快递发货时至少配置 1 个运费模板，可使用全国统一运费快捷创建")
                .applicable(expressEnabled)
                .required(expressEnabled)
                .completed(freightDone)
                .summary(freightSummary(expressEnabled, freightTemplateCount))
                .build());

        int totalApplicable = 0;
        int completedApplicable = 0;
        ShopSetupStepCode currentStep = null;
        boolean allRequiredDone = true;
        for (ShopSetupStepRspDTO step : steps) {
            if (step.isApplicable()) {
                totalApplicable++;
                if (step.isCompleted()) {
                    completedApplicable++;
                }
            }
            if (step.isRequired() && !step.isCompleted()) {
                allRequiredDone = false;
                if (currentStep == null) {
                    currentStep = step.getCode();
                }
            }
        }

        ShopSetupStoreSummaryRspDTO primaryStore = storeSnapshot.primaryStoreId() == null ? null
                : ShopSetupStoreSummaryRspDTO.builder()
                        .id(storeSnapshot.primaryStoreId())
                        .name(storeSnapshot.primaryStoreName())
                        .phone(storeSnapshot.primaryStorePhone())
                        .address(storeSnapshot.primaryStoreAddress())
                        .profileCompleted(storeSnapshot.primaryStoreProfileCompleted())
                        .build();

        return ShopSetupProgressRspDTO.builder()
                .merchantId(merchant.getId())
                .shopCode(merchant.getShopCode())
                .shopName(merchant.getName())
                .logoKey(merchant.getLogoKey())
                .logoUrl(logoUrl)
                .storageEnabled(storageEnabled)
                .businessMode(merchant.getBusinessMode())
                .inventoryMode(merchant.getInventoryMode())
                .inventoryModeLocked(inventoryLocked)
                .expressEnabled(expressEnabled)
                .pickupEnabled(pickupEnabled)
                .activeStoreCount(storeSnapshot.activeStoreCount())
                .hasHqWarehouse(storeSnapshot.hasHqWarehouse())
                .primaryStore(primaryStore)
                .freightTemplateCount(freightTemplateCount)
                .completed(allRequiredDone)
                .completedStepCount(completedApplicable)
                .totalStepCount(totalApplicable)
                .currentStep(currentStep)
                .steps(steps)
                .build();
    }

    private static String inventorySummary(boolean isChain, boolean locked, InventoryMode mode, boolean hasHqWarehouse) {
        if (!isChain) {
            return "单店固定独立库存";
        }
        if (!locked) {
            return "待选择并锁定";
        }
        if (mode == InventoryMode.SHARED) {
            return hasHqWarehouse ? "已锁定：共享库存（总部仓已就绪）" : "已锁定：共享库存（待建总部仓）";
        }
        return "已锁定：独立库存";
    }

    private static String fulfillmentSummary(boolean expressEnabled, boolean pickupEnabled) {
        if (expressEnabled && pickupEnabled) {
            return "已开启：快递发货 + 到店自提";
        }
        if (expressEnabled) {
            return "已开启：快递发货";
        }
        if (pickupEnabled) {
            return "已开启：到店自提";
        }
        return "待配置（至少开启一种）";
    }

    private static String storeSummary(boolean isChain, ShopSetupStoreSnapshot snapshot) {
        if (snapshot.activeStoreCount() <= 0) {
            return "待创建门店（至少 1 家）";
        }
        if (isChain) {
            return "已有 " + snapshot.activeStoreCount() + " 家营业中门店";
        }
        return snapshot.primaryStoreProfileCompleted() ? "默认门店已完善" : "已有默认门店（可补全地址与营业时间）";
    }

    private static String freightSummary(boolean expressEnabled, int count) {
        if (!expressEnabled) {
            return "未开启快递，无需配置";
        }
        return count > 0 ? "已配置 " + count + " 个运费模板" : "待创建运费模板";
    }
}
