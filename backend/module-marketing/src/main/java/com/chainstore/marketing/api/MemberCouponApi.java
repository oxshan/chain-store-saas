package com.chainstore.marketing.api;

/**
 * 用户优惠券状态流转契约（供 F11 下单 / 支付 / 取消 / 退款调用）。
 *
 * <p>所有方法均在当前商户上下文（{@code MerchantContext}）和调用方事务内执行
 * （实现类声明 {@code @Transactional(propagation = Propagation.MANDATORY)}），
 * 并在相同 {@code shopOrderId} 重复调用时保持幂等。
 */
public interface MemberCouponApi {

    /**
     * 下单锁券：UNUSED → LOCKED 并记录 {@code shopOrderId}。
     * 条件更新防并发一券多用；已被同一 {@code shopOrderId} 锁定则幂等返回；
     * 被其他订单锁定、已使用或已过期则抛业务异常。
     */
    void lock(long customerId, long memberCouponId, long shopOrderId);

    /**
     * 支付核销：LOCKED（且 {@code shopOrderId} 匹配）→ USED，写入 {@code usedAt}。
     * 已为同一 {@code shopOrderId} 的 USED 时幂等返回。
     */
    void use(long memberCouponId, long shopOrderId);

    /**
     * 未支付取消订单释放：LOCKED（且 {@code shopOrderId} 匹配）→ UNUSED（已超 validEnd 则 EXPIRED），清空 {@code shopOrderId}。
     * 已释放时幂等返回。
     */
    void release(long memberCouponId, long shopOrderId);

    /**
     * 整单全部退款返还：USED（且 {@code shopOrderId} 匹配）→ UNUSED（已超 validEnd 则 EXPIRED，不延长有效期），清空 {@code shopOrderId} 与 {@code usedAt}。
     * 已返还时幂等返回。
     */
    void returnUsed(long memberCouponId, long shopOrderId);
}
