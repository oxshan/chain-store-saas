package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.common.error.BizException;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantSettingInfo;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.api.PlatformErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** 商户信息查询：给其他模块（{@link MerchantApi}）和本模块的访问校验用。 */
@Service
class MerchantDirectory implements MerchantApi {

    static final Pattern SHOP_CODE = Pattern.compile("^[A-Za-z0-9_-]{1,32}$");

    private final MerchantMapper merchants;
    private final MerchantSettingMapper settings;
    private final PlanMapper plans;
    private final Clock clock;

    MerchantDirectory(MerchantMapper merchants, MerchantSettingMapper settings, PlanMapper plans, Clock clock) {
        this.merchants = merchants;
        this.settings = settings;
        this.plans = plans;
        this.clock = clock;
    }

    Merchant findById(long merchantId) {
        return merchants.selectById(merchantId);
    }

    Merchant requireById(long merchantId) {
        Merchant merchant = merchants.selectById(merchantId);
        if (merchant == null) {
            throw new BizException(PlatformErrorCode.MERCHANT_NOT_FOUND);
        }
        return merchant;
    }

    boolean isPlanExpired(Merchant merchant) {
        return merchant.getPlanExpireAt() != null && !merchant.getPlanExpireAt().isAfter(LocalDateTime.now(clock));
    }

    /** 可用 = 状态正常且套餐未到期（每日任务会把到期商户置为停用，这里的实时判断覆盖任务执行前的空档）。 */
    boolean isAvailable(Merchant merchant) {
        return merchant.getStatus() == MerchantStatus.ACTIVE && !isPlanExpired(merchant);
    }

    /** 商户配置行；审核通过时创建，缺失时按默认值补建。 */
    MerchantSetting settingOf(long merchantId) {
        MerchantSetting setting = settings.selectById(merchantId);
        if (setting == null) {
            MerchantSetting created = defaultSetting(merchantId);
            try {
                settings.insert(created);
            } catch (DuplicateKeyException e) {
                // 并发补建：主键兜底，读先写入的那条
            }
            setting = settings.selectById(merchantId);
        }
        return setting;
    }

    /** data-model「M0」plat_merchant_setting 的默认值。 */
    static MerchantSetting defaultSetting(long merchantId) {
        MerchantSetting setting = new MerchantSetting();
        setting.setMerchantId(merchantId);
        setting.setUnpaidCancelMinutes(15);
        setting.setAutoConfirmDays(7);
        setting.setPointsEarnPerYuan(1);
        setting.setPointsPerYuan(100);
        setting.setPointsMaxDeductRatio(50);
        setting.setAfterSaleDays(7);
        setting.setPickupOverdueDays(0);
        setting.setSignedAutoConfirmDays(3);
        return setting;
    }

    @Override
    public MerchantInfo requireOpenShop(String shopCode) {
        // shop_code 是 VARCHAR(32)；格式不对的直接当不存在，不查库
        Merchant merchant = shopCode == null || !SHOP_CODE.matcher(shopCode).matches() ? null
                : merchants.selectOne(Wrappers.<Merchant>lambdaQuery().eq(Merchant::getShopCode, shopCode));
        if (merchant == null) {
            throw new BizException(PlatformErrorCode.SHOP_NOT_FOUND);
        }
        if (!isAvailable(merchant)) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return toInfo(merchant);
    }

    @Override
    public Optional<MerchantInfo> find(long merchantId) {
        return Optional.ofNullable(merchants.selectById(merchantId)).map(this::toInfo);
    }

    @Override
    public PlanLimits planLimits(long merchantId) {
        Merchant merchant = requireById(merchantId);
        Plan plan = merchant.getPlanId() == null ? null : plans.selectById(merchant.getPlanId());
        // 没有套餐的商户不能新增门店和商品
        return plan == null ? new PlanLimits(0, 0) : new PlanLimits(plan.getMaxStores(), plan.getMaxProducts());
    }

    @Override
    public MerchantSettingInfo settings(long merchantId) {
        requireById(merchantId);
        MerchantSetting s = settingOf(merchantId);
        return new MerchantSettingInfo(s.getUnpaidCancelMinutes(), s.getAutoConfirmDays(), s.getPointsEarnPerYuan(),
                s.getPointsPerYuan(), s.getPointsMaxDeductRatio(), s.getAfterSaleDays(), s.getPickupOverdueDays(),
                s.getSignedAutoConfirmDays());
    }

    private MerchantInfo toInfo(Merchant m) {
        return new MerchantInfo(m.getId(), m.getShopCode(), m.getName(), m.getLogoKey(), m.getBusinessMode(), m.getInventoryMode(),
                Boolean.TRUE.equals(m.getInventoryModeLocked()), Boolean.TRUE.equals(m.getExpressEnabled()),
                Boolean.TRUE.equals(m.getPickupEnabled()), m.getStatus(), m.getPlanExpireAt(), isAvailable(m));
    }
}
