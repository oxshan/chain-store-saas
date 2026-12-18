package com.chainstore.member.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberStatsApi;
import com.chainstore.member.mapper.MemberStatsMapper;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link MemberStatsApi} 实现：按 {@code mbr_member.joined_at} 统计当前商户新增会员数。 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MemberStatsApiImpl implements MemberStatsApi {

    private final MemberStatsMapper memberStatsMapper;

    @Override
    public long countNewMembers(LocalDateTime startInclusive, LocalDateTime endExclusive) {
        MerchantContext.require();
        if (startInclusive == null || endExclusive == null) {
            throw new IllegalArgumentException("统计时间区间起止均不能为空");
        }
        if (!startInclusive.isBefore(endExclusive)) {
            return 0L;
        }
        return memberStatsMapper.countNewMembers(startInclusive, endExclusive);
    }
}
