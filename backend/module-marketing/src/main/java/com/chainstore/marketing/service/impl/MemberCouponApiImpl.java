package com.chainstore.marketing.service.impl;

import com.chainstore.marketing.api.MemberCouponApi;
import com.chainstore.marketing.service.MemberCouponService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberCouponApiImpl implements MemberCouponApi {

    private final MemberCouponService memberCouponService;

    public MemberCouponApiImpl(MemberCouponService memberCouponService) {
        this.memberCouponService = memberCouponService;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void lock(long customerId, long memberCouponId, long shopOrderId) {
        memberCouponService.lock(customerId, memberCouponId, shopOrderId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void use(long memberCouponId, long shopOrderId) {
        memberCouponService.use(memberCouponId, shopOrderId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void release(long memberCouponId, long shopOrderId) {
        memberCouponService.release(memberCouponId, shopOrderId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void returnUsed(long memberCouponId, long shopOrderId) {
        memberCouponService.returnUsed(memberCouponId, shopOrderId);
    }
}
