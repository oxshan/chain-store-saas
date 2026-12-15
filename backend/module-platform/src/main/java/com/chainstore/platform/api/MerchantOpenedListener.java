package com.chainstore.platform.api;

/**
 * 商户开通时各模块初始化自己的数据（账号模块建老板账号、门店模块建默认门店……）。
 *
 * <p>平台模块在审核通过的<b>同一个事务</b>里、<b>新商户的商户上下文</b>中同步调用所有实现：
 * 实现里直接写本模块的商户业务表即可，{@code merchant_id} 由多租户插件写入；抛异常会让整个审核回滚。
 * 实现必须可重入（同一商户被调用两次不产生重复数据）。
 *
 * <p>平台模块是最底层的业务模块，不依赖其他业务模块；其他模块通过实现这里的接口参与商户开通，
 * 这样门店、商品等模块可以反过来依赖平台模块（查套餐限额、商户配置）而不成环。
 */
public interface MerchantOpenedListener {

    void onMerchantOpened(MerchantOpened event);
}
