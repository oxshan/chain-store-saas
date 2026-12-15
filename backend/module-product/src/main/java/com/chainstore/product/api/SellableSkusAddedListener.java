package com.chainstore.product.api;

import com.chainstore.product.api.event.SellableSkusAdded;

/**
 * 可售 SKU 新增时的扩展点。库存模块（F6）实现它，调用自己的 {@code StockApi.initZero}。
 *
 * <p>商品模块在下发 / 同步 / 新建 SKU 的<b>同一个事务</b>里、该商户的商户上下文中同步调用所有实现
 * （做法同 {@code MerchantOpenedListener}）：抛异常会让这次下发 / 同步回滚并按同步任务的规则重试。
 * 没有任何实现时什么也不做。
 *
 * <p>实现必须<b>幂等</b>：同步消费者重试、重复下发都会再次通知同一批 SKU，已有库存记录的不能被重置为 0。
 * 用事件而不是商品模块直接调库存，是为了保持依赖方向 inventory → product，不成环。
 */
public interface SellableSkusAddedListener {

    void onSellableSkusAdded(SellableSkusAdded event);
}
