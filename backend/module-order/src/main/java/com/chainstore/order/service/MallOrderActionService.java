package com.chainstore.order.service;

import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;

/** C 端订单写操作事务服务（在调用方建立的 {@code MerchantContext} 内执行）。 */
public interface MallOrderActionService {

    /** 买家确认收货事务：锁 SHOP/ITEM/PAY 推进为 RECEIVED 并写日志。 */
    MallOrderConfirmReceiveRspDTO confirmReceive(long shopOrderId, long customerId);

    /** 买家软删终态订单事务：置 visible=0 并写日志（已隐藏则幂等返回）。 */
    void softDelete(long shopOrderId, long customerId);
}
