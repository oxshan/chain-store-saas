package com.chainstore.marketing.service;

public interface MemberCouponService {

    void lock(long customerId, long memberCouponId, long shopOrderId);

    void use(long memberCouponId, long shopOrderId);

    void release(long memberCouponId, long shopOrderId);

    void returnUsed(long memberCouponId, long shopOrderId);
}
