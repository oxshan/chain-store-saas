package com.chainstore.member.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberErrorCode;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.api.dto.PointsChangeDTO;
import com.chainstore.member.api.dto.PointsQuoteDTO;
import com.chainstore.member.bo.PointsPostingBO;
import com.chainstore.member.mapper.MemberMapper;
import com.chainstore.member.model.Member;
import com.chainstore.member.service.PointsLedgerService;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import java.util.OptionalInt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link PointsApi} 的实现：参数校验、按商户积分规则换算，记账交给 {@link PointsLedgerService}。 */
@Service
public class PointsApiImpl implements PointsApi {

    private final MemberMapper members;
    private final PointsLedgerService ledgerService;
    private final MerchantSettingApi settings;

    public PointsApiImpl(MemberMapper members, PointsLedgerService ledgerService, MerchantSettingApi settings) {
        this.members = members;
        this.ledgerService = ledgerService;
        this.settings = settings;
    }

    @Override
    public PointsQuoteDTO quoteDeduction(long memberId, long payableAmountBeforePoints, int requestedPoints) {
        if (payableAmountBeforePoints < 0) {
            throw new BizException(MemberErrorCode.AMOUNT_MUST_NOT_BE_NEGATIVE);
        }
        if (requestedPoints < 0) {
            throw new BizException(MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        }
        Member member = members.selectById(memberId);
        if (member == null) {
            throw new BizException(MemberErrorCode.MEMBER_NOT_FOUND);
        }
        MerchantSettings rules = settings.currentReadOnly();
        return PointsCalculator.quote(member.getPointsBalance(), payableAmountBeforePoints, requestedPoints,
                rules.pointsPerYuan(), rules.pointsMaxDeductRatio());
    }

    @Override
    @Transactional
    public PointsChangeDTO use(long memberId, int points, String bizNo) {
        requirePositive(points);
        return ledgerService.post(posting(memberId, PointsBizType.USE, bizNo, points).build());
    }

    @Override
    @Transactional
    public PointsChangeDTO returnUsed(long memberId, int points, String bizNo) {
        requirePositive(points);
        return ledgerService.post(posting(memberId, PointsBizType.USE_RETURN, bizNo, points).build());
    }

    @Override
    @Transactional
    public PointsChangeDTO earn(long memberId, long payAmount, String bizNo) {
        if (payAmount < 0) {
            throw new BizException(MemberErrorCode.AMOUNT_MUST_NOT_BE_NEGATIVE);
        }
        int points = PointsCalculator.earnedPoints(payAmount, settings.current().pointsEarnPerYuan());
        return ledgerService.post(posting(memberId, PointsBizType.EARN, bizNo, points).payAmount(payAmount).build());
    }

    @Override
    public OptionalInt findOriginalEarnedPoints(long memberId, String bizNo) {
        MerchantContext.require();
        return ledgerService.findOriginalEarnedPoints(memberId, bizNo);
    }

    @Override
    @Transactional
    public PointsChangeDTO revokeEarned(long memberId, int points, String bizNo) {
        requirePositive(points);
        return ledgerService.post(posting(memberId, PointsBizType.EARN_REVOKE, bizNo, points).build());
    }

    private static PointsPostingBO.PointsPostingBOBuilder posting(long memberId, PointsBizType type, String bizNo, int points) {
        return PointsPostingBO.builder().memberId(memberId).bizType(type).bizNo(bizNo).points(points);
    }

    private static void requirePositive(int points) {
        if (points <= 0) {
            throw new BizException(MemberErrorCode.POINTS_MUST_BE_POSITIVE);
        }
    }
}
