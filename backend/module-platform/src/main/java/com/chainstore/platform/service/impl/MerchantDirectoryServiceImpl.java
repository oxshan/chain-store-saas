package com.chainstore.platform.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopRef;
import com.chainstore.platform.convert.MerchantConvert;
import com.chainstore.platform.convert.MerchantSettingConvert;
import com.chainstore.platform.mapper.MerchantMapper;
import com.chainstore.platform.mapper.MerchantSettingMapper;
import com.chainstore.platform.mapper.PlanMapper;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantSetting;
import com.chainstore.platform.model.Plan;
import com.chainstore.platform.service.MerchantDirectoryService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** 商户信息查询实现：给对外 API 实现类和本模块的访问校验、设置、管理服务共用。 */
@Service
public class MerchantDirectoryServiceImpl implements MerchantDirectoryService {

    static final Pattern SHOP_CODE = Pattern.compile("^[A-Za-z0-9_-]{1,32}$");

    private final MerchantMapper merchants;
    private final MerchantSettingMapper settings;
    private final PlanMapper plans;
    private final Clock clock;

    public MerchantDirectoryServiceImpl(
            MerchantMapper merchants,
            MerchantSettingMapper settings,
            PlanMapper plans,
            Clock clock) {
        this.merchants = merchants;
        this.settings = settings;
        this.plans = plans;
        this.clock = clock;
    }

    @Override
    public Merchant findById(long merchantId) {
        return merchants.selectById(merchantId);
    }

    @Override
    public Merchant requireById(long merchantId) {
        Merchant merchant = merchants.selectById(merchantId);
        if (merchant == null) {
            throw new BizException(PlatformErrorCode.MERCHANT_NOT_FOUND);
        }
        return merchant;
    }

    @Override
    public boolean isPlanExpired(Merchant merchant) {
        return merchant.getPlanExpireAt() != null && !merchant.getPlanExpireAt().isAfter(LocalDateTime.now(clock));
    }

    /** C 端是否可用 = 状态正常且套餐未到期。实时计算：到期不改状态，续期后立即恢复。 */
    @Override
    public boolean isAvailable(Merchant merchant) {
        return merchant.getStatus() == MerchantStatus.ACTIVE && !isPlanExpired(merchant);
    }

    /**
     * 商户配置行；审核通过时创建，缺失时按默认值补建。
     * 并发补建使用 {@code INSERT ... ON DUPLICATE KEY UPDATE} + 当前读（FOR SHARE），
     * 既避免调用方事务的读快照返回 null，也避免普通 INSERT 撞主键留 S 锁后死锁或 REQUIRES_NEW 耗尽连接池。
     */
    @Override
    public MerchantSetting settingOf(long merchantId) {
        MerchantSetting setting = settings.selectById(merchantId);
        if (setting != null) {
            return setting;
        }
        MerchantSetting created = MerchantSettingConvert.defaultSetting(merchantId);
        LocalDateTime now = LocalDateTime.now(clock);
        created.setCreatedAt(now);
        created.setUpdatedAt(now);
        settings.insertDefaultIfAbsent(created);
        return settings.selectByIdForShare(merchantId);
    }

    @Override
    public MerchantInfo requireOpenShop(String shopCode) {
        // shop_code 是 VARCHAR(32)；格式不对的直接当不存在，不查库
        Merchant merchant = findActiveByShopCode(shopCode);
        if (merchant == null) {
            throw new BizException(PlatformErrorCode.SHOP_NOT_FOUND);
        }
        if (!isAvailable(merchant)) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return MerchantConvert.toInfo(merchant, true);
    }

    @Override
    public Optional<MerchantInfo> findMerchantInfo(long merchantId) {
        return Optional.ofNullable(merchants.selectById(merchantId))
                .map(m -> MerchantConvert.toInfo(m, isAvailable(m)));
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
    public MerchantSettings currentSettings() {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireById(merchantId);
        return MerchantSettingConvert.toApiSettings(merchant, settingOf(merchantId));
    }

    @Override
    public MerchantSettings currentSettingsReadOnly() {
        long merchantId = MerchantContext.require();
        Merchant merchant = requireById(merchantId);
        MerchantSetting setting = settings.selectById(merchantId);
        return MerchantSettingConvert.toApiSettings(
                merchant,
                setting == null ? MerchantSettingConvert.defaultSetting(merchantId) : setting);
    }

    @Override
    public CurrentMerchant currentMerchant() {
        Merchant merchant = requireById(MerchantContext.require());
        return MerchantConvert.toCurrentMerchant(merchant);
    }

    /** {@code active} = 状态正常且套餐未到期：停用和套餐到期的店铺 C 端都显示"暂停营业"。 */
    @Override
    public Optional<ShopRef> findShopRefByCode(String shopCode) {
        Merchant merchant = findActiveByShopCode(shopCode);
        if (merchant == null) {
            return Optional.empty();
        }
        return Optional.of(MerchantConvert.toShopRef(merchant, isAvailable(merchant)));
    }

    private Merchant findActiveByShopCode(String shopCode) {
        if (shopCode == null || !SHOP_CODE.matcher(shopCode).matches()) {
            return null;
        }
        return merchants.selectByShopCode(shopCode);
    }
}
