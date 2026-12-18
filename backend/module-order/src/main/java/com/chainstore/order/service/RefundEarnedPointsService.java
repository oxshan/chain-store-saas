package com.chainstore.order.service;

public interface RefundEarnedPointsService {

    /**
     * 退款成功落库并执行 {@link OrderAfterSaleService#synchronize} 后，在关闭 SHOP / PAY 前同事务调用。
     * 按同 PAY 单下全部已退款售后的累计实退现金比例扣回原支付发放的赠分（尾差守恒），
     * 按 {@code AFTER_SALE:{afterSaleId}} 幂等重放，异常时回滚整个退款事务。
     *
     * @return 本次售后实际扣回的积分数（非负整数）：无需扣回时返回 {@code 0}；
     *         调用 {@code PointsApi#revokeEarned} 后返回实际扣减量（即 {@code -changePoints}），
     *         余额不足扣到 0 时返回实际扣减值（可能小于按比例应撤回值，甚至为 {@code 0}）；
     *         同 {@code afterSaleId} 幂等重放时返回首次记账记录的实际扣减值。
     */
    int revoke(long shopId, long locationId, long customerId, long afterSaleId);
}
