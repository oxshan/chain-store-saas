package com.chainstore.member.api;

import java.util.Optional;

/** 会员（按商户隔离，PRD R6 / R8）。所有方法都在当前商户上下文里执行。 */
public interface MemberApi {

    /**
     * 只读查询当前商户的会员 ID，供订单预览使用。不加行锁，不补建会员，查询异常直接抛出。
     *
     * @param customerId 调用方从当前认证身份取得的顾客 ID
     * @return 会员 ID；仅该顾客在当前商户尚未入会时返回空，此时预览按零积分处理
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     */
    Optional<Long> findMemberId(long customerId);

    /**
     * 确保顾客是当前商户的会员，不是就建一个（{@code joined_at} 只在首次写入）。按 (商户, 顾客) 幂等，并发调用也只建一个。
     * 入会主要靠消费登录事件完成，这里给下单等场景兜底（消息还没消费到时）。在调用方事务里执行。
     *
     * @return 会员 ID
     * @throws com.chainstore.common.tenant.MissingMerchantContextException 没有商户上下文
     */
    long ensureMember(long customerId);
}
