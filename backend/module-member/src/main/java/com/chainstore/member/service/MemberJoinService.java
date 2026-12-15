package com.chainstore.member.service;

import com.chainstore.auth.api.CustomerLoggedInShop;

/** 入会：顾客在店铺登录后自动成为该商户的会员（PRD R8）。 */
public interface MemberJoinService {

    /** 处理登录事件消息体（JSON）；格式错误的消息记日志后忽略（重试也不会成功）。 */
    void onLoginEvent(String payload);

    /** 按事件里的商户进入商户上下文，按 (商户, 顾客) 幂等建会员。 */
    void join(CustomerLoggedInShop event);
}
