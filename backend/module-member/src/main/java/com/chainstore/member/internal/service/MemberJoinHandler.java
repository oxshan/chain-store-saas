package com.chainstore.member.internal.service;

import com.chainstore.auth.api.CustomerLoggedInShop;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 处理 {@link CustomerLoggedInShop}：顾客在店铺登录后自动成为该商户的会员（PRD R8）。
 * 按消息里的 merchantId 进入商户上下文；按 (商户, 顾客) 幂等，重复投递、每次登录都发都没关系。
 */
@Component
public class MemberJoinHandler {

    private static final Logger log = LoggerFactory.getLogger(MemberJoinHandler.class);

    private final MemberApi members;
    private final JsonMapper json;

    public MemberJoinHandler(MemberApi members, JsonMapper json) {
        this.members = members;
        this.json = json;
    }

    /** @param body 消息体（{@link CustomerLoggedInShop} 的 JSON） */
    public void onMessage(String body) {
        CustomerLoggedInShop event;
        try {
            event = json.readValue(body, CustomerLoggedInShop.class);
        } catch (JacksonException e) {
            // 格式错误的消息重试也不会成功，记日志后丢弃
            log.warn("忽略无法解析的登录事件: {}", body, e);
            return;
        }
        if (event == null || event.customerId() == null || event.merchantId() == null) {
            log.warn("忽略缺少 customerId / merchantId 的登录事件: {}", body);
            return;
        }
        handle(event);
    }

    public void handle(CustomerLoggedInShop event) {
        long memberId = MerchantContext.callAs(event.merchantId(), () -> members.ensureMember(event.customerId()));
        log.debug("顾客 {} 在商户 {} 的会员 {}", event.customerId(), event.merchantId(), memberId);
    }
}
