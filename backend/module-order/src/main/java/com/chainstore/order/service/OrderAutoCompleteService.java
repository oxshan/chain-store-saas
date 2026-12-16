package com.chainstore.order.service;

/** 售后期到期自动完结服务（要求调用方已在 {@code MerchantContext} 内）。 */
public interface OrderAutoCompleteService {

    /**
     * 若店铺单处于 {@code RECEIVED}、已到达 {@code expired_at} 且全部明细无进行中售后，
     * 推进三级订单至 {@code COMPLETED}。
     *
     * @param shopOrderId SHOP 级订单 ID
     * @return 本次是否实际完成了自动完结（不满足条件或存在进行中售后时幂等返回 {@code false}）
     */
    boolean autoCompleteIfExpired(long shopOrderId);
}
