package com.chainstore.order.service;

/** 自提单超期未取标记服务（要求调用方已在 {@code MerchantContext} 内）。 */
public interface OrderPickupOverdueService {

    /**
     * 扫描当前商户下超期未核销的自提 SHOP 订单，幂等标记 {@code status_ex = PICKUP_OVERDUE} 并写系统日志。
     *
     * @param batchSize 单批最大处理条数
     * @return 本次实际标记成功的订单数
     */
    int markOverduePickupOrdersInCurrentMerchant(int batchSize);
}
