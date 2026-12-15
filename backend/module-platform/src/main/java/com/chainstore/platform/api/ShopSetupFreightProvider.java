package com.chainstore.platform.api;

/**
 * 开店初始化引导的运费模板进度查询扩展点（由履约模块实现）。
 *
 * <p>在<b>当前商户上下文</b>中调用。
 */
public interface ShopSetupFreightProvider {

    /** 当前商户的运费模板数量（不含已删除）。 */
    int countFreightTemplates();
}
