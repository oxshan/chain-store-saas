package com.chainstore.member.mq;

import com.chainstore.auth.api.CustomerLoggedInShop;
import com.chainstore.member.service.MemberJoinService;
import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.client.annotation.RocketMQMessageListener;
import org.apache.rocketmq.client.apis.consumer.ConsumeResult;
import org.apache.rocketmq.client.apis.message.MessageView;
import org.apache.rocketmq.client.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 订阅 F4 的登录事件做自动入会。消费组需要在 deploy/docker-compose.yml 的 rocketmq-init 里登记。 */
@Component
@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")
@RocketMQMessageListener(topic = CustomerLoggedInShop.TOPIC, consumerGroup = CustomerLoggedInShopConsumer.GROUP, tag = "*")
public class CustomerLoggedInShopConsumer implements RocketMQListener {

    public static final String GROUP = "member-customer-logged-in-shop";
    private static final Logger log = LoggerFactory.getLogger(CustomerLoggedInShopConsumer.class);

    private final MemberJoinService joinService;

    public CustomerLoggedInShopConsumer(MemberJoinService joinService) {
        this.joinService = joinService;
    }

    @Override
    public ConsumeResult consume(MessageView message) {
        try {
            joinService.onLoginEvent(StandardCharsets.UTF_8.decode(message.getBody()).toString());
            return ConsumeResult.SUCCESS;
        } catch (RuntimeException e) {
            log.warn("处理登录事件失败，稍后重试: msgId={}", message.getMessageId(), e);
            return ConsumeResult.FAILURE;
        }
    }
}
