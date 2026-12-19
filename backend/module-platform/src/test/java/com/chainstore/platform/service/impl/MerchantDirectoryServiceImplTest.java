package com.chainstore.platform.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.convert.MerchantSettingConvert;
import com.chainstore.platform.mapper.MerchantMapper;
import com.chainstore.platform.mapper.MerchantSettingMapper;
import com.chainstore.platform.mapper.PlanMapper;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantSetting;
import com.chainstore.platform.model.Plan;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** 商户是否可用的判断，以及套餐限额。 */
class MerchantDirectoryServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 12, 0, 0);

    private final MerchantMapper merchants = mock(MerchantMapper.class);
    private final MerchantSettingMapper settings = mock(MerchantSettingMapper.class);
    private final PlanMapper plans = mock(PlanMapper.class);
    private final MerchantDirectoryServiceImpl directory = new MerchantDirectoryServiceImpl(merchants, settings, plans,
            Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));

    private static Merchant merchant(MerchantStatus status, LocalDateTime expireAt) {
        Merchant merchant = new Merchant();
        merchant.setId(1L);
        merchant.setShopCode("abcd2345");
        merchant.setStatus(status);
        merchant.setPlanExpireAt(expireAt);
        return merchant;
    }

    @Test
    void activeMerchantWithFuturePlanIsAvailable() {
        assertThat(directory.isAvailable(merchant(MerchantStatus.ACTIVE, NOW.plusSeconds(1)))).isTrue();
        // 没有到期时间 = 不过期
        assertThat(directory.isAvailable(merchant(MerchantStatus.ACTIVE, null))).isTrue();
    }

    @Test
    void planExpiresExactlyAtTheExpireTime() {
        assertThat(directory.isPlanExpired(merchant(MerchantStatus.ACTIVE, NOW.plusNanos(1_000_000)))).isFalse();
        assertThat(directory.isPlanExpired(merchant(MerchantStatus.ACTIVE, NOW))).isTrue();
        assertThat(directory.isAvailable(merchant(MerchantStatus.ACTIVE, NOW))).isFalse();
        assertThat(directory.isAvailable(merchant(MerchantStatus.ACTIVE, NOW.minusDays(1)))).isFalse();
    }

    @Test
    void suspendedMerchantIsUnavailableEvenWithAValidPlan() {
        assertThat(directory.isAvailable(merchant(MerchantStatus.SUSPENDED, NOW.plusYears(1)))).isFalse();
    }

    @Test
    void requireOpenShopDistinguishesMissingFromClosed() {
        when(merchants.selectByShopCode("nope")).thenReturn(null);
        assertThatThrownBy(() -> directory.requireOpenShop("nope"))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.code()).isEqualTo(113001));

        when(merchants.selectByShopCode("abcd2345")).thenReturn(merchant(MerchantStatus.ACTIVE, NOW.minusSeconds(1)));
        assertThatThrownBy(() -> directory.requireOpenShop("abcd2345"))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.code()).isEqualTo(111001);
                    assertThat(e.getMessage()).isEqualTo("店铺暂停营业");
                });

        when(merchants.selectByShopCode("abcd2345")).thenReturn(merchant(MerchantStatus.ACTIVE, NOW.plusDays(1)));
        assertThat(directory.requireOpenShop("abcd2345").available()).isTrue();
    }

    @Test
    void planLimitsComeFromTheMerchantsPlanAndAreZeroWithoutOne() {
        Merchant withPlan = merchant(MerchantStatus.ACTIVE, null);
        withPlan.setPlanId(9L);
        Plan plan = new Plan();
        plan.setMaxStores(10);
        plan.setMaxProducts(500);
        when(merchants.selectById(1L)).thenReturn(withPlan);
        when(plans.selectById(9L)).thenReturn(plan);
        assertThat(directory.planLimits(1L)).isEqualTo(new PlanLimits(10, 500));

        when(merchants.selectById(2L)).thenReturn(merchant(MerchantStatus.ACTIVE, null));
        assertThat(directory.planLimits(2L)).isEqualTo(new PlanLimits(0, 0));

        when(merchants.selectById(3L)).thenReturn(null);
        assertThatThrownBy(() -> directory.planLimits(3L))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.code()).isEqualTo(113003));
    }

    @Test
    void missingSettingsUseOnlyPlainReadsAndKeepMerchantFlags() {
        Merchant merchant = merchant(MerchantStatus.ACTIVE, null);
        merchant.setInventoryMode(InventoryMode.SHARED);
        merchant.setInventoryModeLocked(true);
        merchant.setPickupEnabled(true);
        when(merchants.selectById(1L)).thenReturn(merchant);

        assertThat(MerchantContext.callAs(1L, directory::currentSettingsReadOnly))
                .isEqualTo(new MerchantSettings(15, 7, 1, 100, 50, 7, 0, 3, false, true, InventoryMode.SHARED, true));

        verify(merchants).selectById(1L);
        verify(settings).selectById(1L);
        verifyNoMoreInteractions(merchants, settings, plans);
    }

    @Test
    void failedReadDoesNotFallBackToDefaults() {
        IllegalStateException failure = new IllegalStateException("读取商户设置失败");
        when(merchants.selectById(1L)).thenReturn(merchant(MerchantStatus.ACTIVE, null));
        when(settings.selectById(1L)).thenThrow(failure);

        assertThatThrownBy(() -> MerchantContext.callAs(1L, directory::currentSettingsReadOnly)).isSameAs(failure);
        verify(settings).selectById(1L);
        verifyNoMoreInteractions(settings);
    }

    @Test
    void settingOfInsertsDefaultAndUsesCurrentReadWhenMissing() {
        MerchantSetting committed = MerchantSettingConvert.defaultSetting(10L);
        committed.setUnpaidCancelMinutes(30);
        when(settings.selectById(10L)).thenReturn(null);
        when(settings.insertDefaultIfAbsent(any(MerchantSetting.class))).thenReturn(0);
        when(settings.selectByIdForShare(10L)).thenReturn(committed);

        MerchantSetting result = directory.settingOf(10L);

        assertThat(result).isSameAs(committed);
        assertThat(result.getUnpaidCancelMinutes()).isEqualTo(30);
    }
}
