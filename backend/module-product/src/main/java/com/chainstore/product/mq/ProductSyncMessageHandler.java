package com.chainstore.product.mq;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.product.bo.ProductSyncMessageBO;
import com.chainstore.product.service.ProductSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 处理一条商品同步消息：在消息里的商户上下文中合并副本；失败时让 RocketMQ 重投，第 {@value #MAX_ATTEMPTS} 次仍失败则记为 FAILED
 * （后台同步任务里可看到原因并重试）。消费者和测试都走这里。
 */
@Component
public class ProductSyncMessageHandler {

    /** 最多尝试次数（data-model：失败重试 3 次后 FAILED） */
    public static final int MAX_ATTEMPTS = 3;
    private static final Logger log = LoggerFactory.getLogger(ProductSyncMessageHandler.class);

    private final ProductSyncService sync;
    private final JsonMapper json;

    public ProductSyncMessageHandler(ProductSyncService sync, JsonMapper json) {
        this.sync = sync;
        this.json = json;
    }

    public ProductSyncMessageBO parse(String body) {
        return json.readValue(body, ProductSyncMessageBO.class);
    }

    /**
     * @param attempt 第几次投递（从 1 开始）
     * @return true = 处理完毕（成功或已记为失败），false = 需要重投
     */
    public boolean handle(ProductSyncMessageBO message, int attempt) {
        return MerchantContext.callAs(message.getMerchantId(), () -> {
            try {
                sync.process(message);
                return true;
            } catch (RuntimeException e) {
                if (attempt < MAX_ATTEMPTS) {
                    log.warn("商品同步失败，稍后重试: msgKey={} attempt={}", message.getMsgKey(), attempt, e);
                    return false;
                }
                log.error("商品同步重试 {} 次仍失败，记为 FAILED: msgKey={}", attempt, message.getMsgKey(), e);
                sync.markFailed(message, reasonOf(e));
                return true;
            }
        });
    }

    /** 给商户看的失败原因：业务错误用提示语，其他不暴露内部信息。 */
    static String reasonOf(RuntimeException e) {
        return e instanceof BizException ? e.getMessage() : "系统繁忙，同步失败，请稍后重试";
    }
}
