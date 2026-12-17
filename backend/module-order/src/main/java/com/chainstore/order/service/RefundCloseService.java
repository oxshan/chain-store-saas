package com.chainstore.order.service;

public interface RefundCloseService {

    /**
     * 在退款成功落库、{@link OrderAfterSaleService#synchronize} 和所需权益处理完成后，同事务最后调用。
     * 仅一期单店铺订单整单退完时关闭三级订单。重放仍须校验原售后单和累计退款。
     */
    void closeIfFullyRefunded(long shopId, long locationId, long customerId, long afterSaleId);
}
