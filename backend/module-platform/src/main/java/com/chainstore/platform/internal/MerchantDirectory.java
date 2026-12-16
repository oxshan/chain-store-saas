package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantInfoApi;
import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.api.PlatformErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** 商户信息查询：给其他模块（{@link MerchantApi}、{@link MerchantSettingApi}、{@link MerchantInfoApi}）和本模块的访问校验用。 */
@Service
class MerchantDirectory implements MerchantApi, MerchantSettingApi {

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

    /** C 端是否可用 = 状态正常且套餐未到期。实时计算：到期不改状态，续期后立即恢复。 */
    boolean isAvailable(Merchant merchant) {
        return merchant.getStatus() == MerchantStatus.ACTIVE && !isPlanExpired(merchant);
    }

    /**
     * 商户配置行；审核通过时创建，缺失时按默认值补建。
     * 并发补建使用 {@code INSERT ... ON DUPLICATE KEY UPDATE} + 当前读（FOR SHARE），
     * 既避免调用方事务的读快照返回 null，也避免普通 INSERT 撞主键留 S 锁后死锁或 REQUIRES_NEW 耗尽连接池。
     */
    MerchantSetting settingOf(long merchantId) {
        MerchantSetting setting = settings.selectById(merchantId);
        if (setting != null) {
            return setting;
        }
        MerchantSetting created = defaultSetting(merchantId);
        LocalDateTime now = LocalDateTime.now(clock);
        created.setCreatedAt(now);
        created.setUpdatedAt(now);
        settings.insertDefaultIfAbsent(created);
        return settings.selectByIdForShare(merchantId);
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

    /**
     * 商户和设置都是平台级表（多租户插件不加条件），所以商户 ID 只取 {@link MerchantContext#require()}：
     * 没有商户上下文就抛异常，绝不退化成"查所有商户"或接受外部传入的 ID。
     */
    @Override
    public MerchantSettings current() {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireById(merchantId);
        return toSettings(merchant, settingOf(merchantId));
    }

    @Override
    public MerchantSettings currentReadOnly() {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireById(merchantId);
        MerchantSetting setting = settings.selectById(merchantId);
        return toSettings(merchant, setting == null ? defaultSetting(merchantId) : setting);
    }

    private static MerchantSettings toSettings(Merchant merchant, MerchantSetting setting) {
        return new MerchantSettings(setting.getUnpaidCancelMinutes(), setting.getAutoConfirmDays(),
                setting.getPointsEarnPerYuan(), setting.getPointsPerYuan(), setting.getPointsMaxDeductRatio(),
                setting.getAfterSaleDays(), setting.getPickupOverdueDays(), setting.getSignedAutoConfirmDays(),
                Boolean.TRUE.equals(merchant.getExpressEnabled()), Boolean.TRUE.equals(merchant.getPickupEnabled()),
                merchant.getInventoryMode(), Boolean.TRUE.equals(merchant.getInventoryModeLocked()));
    }

    CurrentMerchant currentMerchant() {
        Merchant m = requireById(MerchantContext.require());
        return new CurrentMerchant(m.getId(), m.getShopCode(), m.getName(), m.getBusinessMode());
    }

    private MerchantInfo toInfo(Merchant m) {
        return new MerchantInfo(m.getId(), m.getShopCode(), m.getName(), m.getLogoKey(), m.getBusinessMode(), m.getInventoryMode(),
                Boolean.TRUE.equals(m.getInventoryModeLocked()), Boolean.TRUE.equals(m.getExpressEnabled()),
                Boolean.TRUE.equals(m.getPickupEnabled()), m.getStatus(), m.getPlanExpireAt(), isAvailable(m));
    }
}
