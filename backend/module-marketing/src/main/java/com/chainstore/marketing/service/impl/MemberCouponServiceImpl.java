package com.chainstore.marketing.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.marketing.api.MarketingErrorCode;
import com.chainstore.marketing.enums.MemberCouponStatus;
import com.chainstore.marketing.mapper.MemberCouponMapper;
import com.chainstore.marketing.model.MemberCoupon;
import com.chainstore.marketing.service.MemberCouponService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberCouponServiceImpl implements MemberCouponService {

    private final MemberCouponMapper memberCouponMapper;
    private final Clock clock;

    public MemberCouponServiceImpl(MemberCouponMapper memberCouponMapper, Clock clock) {
        this.memberCouponMapper = memberCouponMapper;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void lock(long customerId, long memberCouponId, long shopOrderId) {
        MemberCoupon coupon = memberCouponMapper.selectByIdForUpdate(memberCouponId);
        if (coupon == null || !Long.valueOf(customerId).equals(coupon.getCustomerId())) {
            throw new BizException(MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        }
        if (MemberCouponStatus.LOCKED.name().equals(coupon.getStatus())
                && Objects.equals(shopOrderId, coupon.getShopOrderId())) {
            return;
        }
        if (!MemberCouponStatus.UNUSED.name().equals(coupon.getStatus())) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (now.isBefore(coupon.getValidStart())) {
            throw new BizException(MarketingErrorCode.COUPON_NOT_USABLE, "优惠券尚未到生效时间");
        }
        if (now.isAfter(coupon.getValidEnd())) {
            throw new BizException(MarketingErrorCode.COUPON_NOT_USABLE, "优惠券已过期");
        }
        int updated = memberCouponMapper.lockCoupon(memberCouponId, customerId, shopOrderId, now);
        if (updated == 0) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void use(long memberCouponId, long shopOrderId) {
        MemberCoupon coupon = memberCouponMapper.selectByIdForUpdate(memberCouponId);
        if (coupon == null) {
            throw new BizException(MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        }
        if (MemberCouponStatus.USED.name().equals(coupon.getStatus())
                && Objects.equals(shopOrderId, coupon.getShopOrderId())) {
            return;
        }
        if (!MemberCouponStatus.LOCKED.name().equals(coupon.getStatus())
                || !Objects.equals(shopOrderId, coupon.getShopOrderId())) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = memberCouponMapper.useCoupon(memberCouponId, shopOrderId, now);
        if (updated == 0) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void release(long memberCouponId, long shopOrderId) {
        MemberCoupon coupon = memberCouponMapper.selectByIdForUpdate(memberCouponId);
        if (coupon == null) {
            throw new BizException(MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        }
        if ((MemberCouponStatus.UNUSED.name().equals(coupon.getStatus())
                || MemberCouponStatus.EXPIRED.name().equals(coupon.getStatus()))
                && coupon.getShopOrderId() == null) {
            return;
        }
        if (!MemberCouponStatus.LOCKED.name().equals(coupon.getStatus())
                || !Objects.equals(shopOrderId, coupon.getShopOrderId())) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String targetStatus = now.isAfter(coupon.getValidEnd())
                ? MemberCouponStatus.EXPIRED.name()
                : MemberCouponStatus.UNUSED.name();
        int updated = memberCouponMapper.releaseCoupon(memberCouponId, shopOrderId, targetStatus, now);
        if (updated == 0) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void returnUsed(long memberCouponId, long shopOrderId) {
        MemberCoupon coupon = memberCouponMapper.selectByIdForUpdate(memberCouponId);
        if (coupon == null) {
            throw new BizException(MarketingErrorCode.MEMBER_COUPON_NOT_FOUND);
        }
        if ((MemberCouponStatus.UNUSED.name().equals(coupon.getStatus())
                || MemberCouponStatus.EXPIRED.name().equals(coupon.getStatus()))
                && coupon.getShopOrderId() == null) {
            return;
        }
        if (!MemberCouponStatus.USED.name().equals(coupon.getStatus())
                || !Objects.equals(shopOrderId, coupon.getShopOrderId())) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        String targetStatus = now.isAfter(coupon.getValidEnd())
                ? MemberCouponStatus.EXPIRED.name()
                : MemberCouponStatus.UNUSED.name();
        int updated = memberCouponMapper.returnUsedCoupon(memberCouponId, shopOrderId, targetStatus, now);
        if (updated == 0) {
            throw new BizException(MarketingErrorCode.COUPON_STATUS_CONFLICT);
        }
    }
}
