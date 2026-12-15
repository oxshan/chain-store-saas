package com.chainstore.member.service.impl;

import com.chainstore.auth.api.CustomerLoggedInShop;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.service.MemberJoinService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 按消息里的 merchantId 进入商户上下文；按 (商户, 顾客) 幂等，重复投递、每次登录都发都没关系。 */
@Service
public class MemberJoinServiceImpl implements MemberJoinService {

    private static final Logger log = LoggerFactory.getLogger(MemberJoinServiceImpl.class);

    private final MemberApi members;
    private final JsonMapper json;

    public MemberJoinServiceImpl(MemberApi members, JsonMapper json) {
        this.members = members;
        this.json = json;
    }

    @Override
    public void onLoginEvent(String payload) {
        CustomerLoggedInShop event;
        try {
            event = json.readValue(payload, CustomerLoggedInShop.class);
        } catch (JacksonException e) {
            log.warn("忽略无法解析的登录事件: {}", payload, e);
            return;
        }
        if (event == null || event.customerId() == null || event.merchantId() == null) {
            log.warn("忽略缺少 customerId / merchantId 的登录事件: {}", payload);
            return;
        }
        join(event);
    }

    @Override
    public void join(CustomerLoggedInShop event) {
        long memberId = MerchantContext.callAs(event.merchantId(), () -> members.ensureMember(event.customerId()));
        log.debug("顾客 {} 在商户 {} 的会员 {}", event.customerId(), event.merchantId(), memberId);
    }
}
