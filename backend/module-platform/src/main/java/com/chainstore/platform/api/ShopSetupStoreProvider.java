package com.chainstore.platform.api;

/**
 * 开店初始化引导的门店进度查询扩展点（由门店模块实现）。
 *
 * <p>在<b>当前商户上下文</b>中调用。
 */
public interface ShopSetupStoreProvider {

    ShopSetupStoreSnapshot currentSnapshot();
}
