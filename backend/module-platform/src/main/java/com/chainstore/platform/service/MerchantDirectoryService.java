package com.chainstore.platform.service;

import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.api.ShopRef;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantSetting;
import java.util.Optional;

/** 商户信息与基础状态查询服务（供本模块服务与对外 API 实现共用）。 */
public interface MerchantDirectoryService {

    Merchant findById(long merchantId);

    Merchant requireById(long merchantId);

    boolean isPlanExpired(Merchant merchant);

    boolean isAvailable(Merchant merchant);

    MerchantSetting settingOf(long merchantId);

    MerchantInfo requireOpenShop(String shopCode);

    Optional<MerchantInfo> findMerchantInfo(long merchantId);

    PlanLimits planLimits(long merchantId);

    MerchantSettings currentSettings();

    MerchantSettings currentSettingsReadOnly();

    CurrentMerchant currentMerchant();

    Optional<ShopRef> findShopRefByCode(String shopCode);
}
