package com.chainstore.platform.convert;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.ShopSetupStoreSnapshot;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;
import com.chainstore.platform.enums.ShopSetupStepCode;
import com.chainstore.platform.internal.Merchant;
import org.junit.jupiter.api.Test;

class ShopSetupConvertTest {

    private static Merchant merchant(BusinessMode businessMode, InventoryMode inventoryMode, boolean locked,
            boolean express, boolean pickup) {
        Merchant m = new Merchant();
        m.setId(1001L);
        m.setShopCode("JZDG01");
        m.setName("橘子蛋糕");
        m.setBusinessMode(businessMode);
        m.setInventoryMode(inventoryMode);
        m.setInventoryModeLocked(locked);
        m.setExpressEnabled(express);
        m.setPickupEnabled(pickup);
        return m;
    }

    @Test
    void singleStorePickupOnlyCompletesWithoutFreightTemplate() {
        Merchant m = merchant(BusinessMode.SINGLE, InventoryMode.PER_STORE, true, false, true);
        ShopSetupStoreSnapshot store = new ShopSetupStoreSnapshot(1, false, 10L, "默认店", "13800000000", "南京西路1号", true);

        ShopSetupProgressRspDTO progress = ShopSetupConvert.toProgress(m, null, false, store, 0);

        assertThat(progress.isCompleted()).isTrue();
        assertThat(progress.getCurrentStep()).isNull();
        // 单店 + 仅自提：适用步骤为 经营信息、履约方式、门店设置（共 3 步）
        assertThat(progress.getTotalStepCount()).isEqualTo(3);
        assertThat(progress.getCompletedStepCount()).isEqualTo(3);
        assertThat(progress.getSteps()).filteredOn(s -> s.getCode() == ShopSetupStepCode.INVENTORY_MODE)
                .singleElement().satisfies(s -> {
                    assertThat(s.isApplicable()).isFalse();
                    assertThat(s.isRequired()).isFalse();
                    assertThat(s.isCompleted()).isTrue();
                });
        assertThat(progress.getSteps()).filteredOn(s -> s.getCode() == ShopSetupStepCode.FREIGHT_TEMPLATE)
                .singleElement().satisfies(s -> {
                    assertThat(s.isApplicable()).isFalse();
                    assertThat(s.isRequired()).isFalse();
                    assertThat(s.isCompleted()).isTrue();
                });
    }

    @Test
    void singleStoreWithExpressRequiresFreightTemplate() {
        Merchant m = merchant(BusinessMode.SINGLE, InventoryMode.PER_STORE, true, true, false);
        ShopSetupStoreSnapshot store = new ShopSetupStoreSnapshot(1, false, 10L, "默认店", "13800000000", null, false);

        ShopSetupProgressRspDTO progress = ShopSetupConvert.toProgress(m, null, false, store, 0);

        assertThat(progress.isCompleted()).isFalse();
        assertThat(progress.getCurrentStep()).isEqualTo(ShopSetupStepCode.FREIGHT_TEMPLATE);
        assertThat(progress.getTotalStepCount()).isEqualTo(4);
        assertThat(progress.getCompletedStepCount()).isEqualTo(3);
    }

    @Test
    void chainStoreSharedModeRequiresHqWarehouseStoreAndFreight() {
        Merchant m = merchant(BusinessMode.CHAIN, InventoryMode.SHARED, true, true, true);
        ShopSetupStoreSnapshot noHqNoStore = new ShopSetupStoreSnapshot(0, false, null, null, null, null, false);

        ShopSetupProgressRspDTO incomplete = ShopSetupConvert.toProgress(m, null, false, noHqNoStore, 0);
        assertThat(incomplete.isCompleted()).isFalse();
        assertThat(incomplete.getCurrentStep()).isEqualTo(ShopSetupStepCode.INVENTORY_MODE);
        assertThat(incomplete.getTotalStepCount()).isEqualTo(5);
        assertThat(incomplete.getCompletedStepCount()).isEqualTo(2);

        ShopSetupStoreSnapshot readyStore = new ShopSetupStoreSnapshot(2, true, 20L, "静安寺店", "400-820-6688", "静安区1号", true);
        ShopSetupProgressRspDTO done = ShopSetupConvert.toProgress(m, "https://img/logo.png", true, readyStore, 1);
        assertThat(done.isCompleted()).isTrue();
        assertThat(done.getCurrentStep()).isNull();
        assertThat(done.getCompletedStepCount()).isEqualTo(5);
        assertThat(done.getTotalStepCount()).isEqualTo(5);
        assertThat(done.getLogoUrl()).isEqualTo("https://img/logo.png");
        assertThat(done.isStorageEnabled()).isTrue();
    }
}
