package com.chainstore.order.service;

public interface RefundPickupService {

    /**
     * 退款成功落库并 synchronize 后、关闭 SHOP 和 PAY 前，在同一事务内释放全退订单的未用自提预约。
     * locationId 为 SHOP 所属库存点，自提门店和预约业务号取自锁定的 SHOP。
     */
    void releaseIfFullyRefunded(long shopId, long locationId, long customerId, long afterSaleId);
}
