package com.chainstore.auth.api;

/**
 * 领域事件：顾客在某个商户的店铺里登录成功。
 *
 * <p>通过本地消息表发到 RocketMQ 主题 {@value #TOPIC}（至少一次投递，同一顾客每次登录都会发）。
 * 会员模块（F8）订阅它做"首次进入商户自动成为会员"，消费端按 (merchantId, customerId) 幂等。
 *
 * @param customerId 顾客 ID
 * @param merchantId 登录所在店铺的商户 ID
 */
public record CustomerLoggedInShop(Long customerId, Long merchantId) {

    public static final String TOPIC = "customer-logged-in-shop";
}
