package com.chainstore.member.api;

/** 会员（按商户隔离，PRD R6 / R8）。所有方法都在当前商户上下文里执行。 */
public interface MemberApi {

    /**
     * 确保顾客是当前商户的会员，不是就建一个（{@code joined_at} 只在首次写入）。按 (商户, 顾客) 幂等，并发调用也只建一个。
     * 入会主要靠消费登录事件完成，这里给下单等场景兜底（消息还没消费到时）。在调用方事务里执行。
     *
     * @return 会员 ID
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     */
    long ensureMember(long customerId);
}
