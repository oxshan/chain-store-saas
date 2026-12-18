package com.chainstore.member.api;

import java.time.LocalDateTime;

/** 会员统计汇总（只读）。所有方法都在当前商户上下文里执行。 */
public interface MemberStatsApi {

    /**
     * 统计当前商户指定半开时间区间 {@code [startInclusive, endExclusive)} 内的新增会员数。
     *
     * <p>按 {@code mbr_member.joined_at} 统计（与会员列表 {@code MemberMapper.selectMemberPage} 的入会时间筛选口径完全一致，
     * 命中索引 {@code idx_merchant_joined(merchant_id, joined_at)}）。会员表无软删字段，商户条件由多租户插件自动注入。
     *
     * @param startInclusive 起始时间（含），不能为空
     * @param endExclusive   结束时间（不含），不能为空；若不晚于 {@code startInclusive} 则返回 {@code 0}
     * @return 新增会员数量
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     */
    long countNewMembers(LocalDateTime startInclusive, LocalDateTime endExclusive);
}
