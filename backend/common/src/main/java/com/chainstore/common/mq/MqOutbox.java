package com.chainstore.common.mq;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * 本地消息表（{@code sys_mq_outbox}）的写入端：在业务事务里登记一条待发消息，事务提交后由 {@link OutboxDispatcher} 投递到 RocketMQ。
 *
 * <pre>{@code
 * @Transactional
 * public void createOrder(...) {
 *     ... // 写订单
 *     outbox.publishAt("order-timeout", null, "order-timeout:" + orderNo, new OrderTimeout(orderNo), autoCancelAt);
 * }
 * }</pre>
 *
 * <p>投递是"至少一次"：消费端必须按 {@code msgKey} 或业务唯一键做幂等。
 */
public class MqOutbox {

    private final JdbcClient jdbc;
    private final SnowflakeIdGenerator ids;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public MqOutbox(JdbcClient jdbc, SnowflakeIdGenerator ids, JsonMapper jsonMapper, Clock clock) {
        this.jdbc = jdbc;
        this.ids = ids;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** 登记一条尽快投递的消息。参数含义见 {@link #publishAt}。 */
    public boolean publish(String topic, String tag, String msgKey, Object payload) {
        return publishAt(topic, tag, msgKey, payload, null);
    }

    /**
     * 登记一条消息。
     *
     * @param topic     主题
     * @param tag       标签，可为 null
     * @param msgKey    业务唯一键（全局唯一，建议 {@code 业务类型:业务单号}），同一个 key 只会登记一次
     * @param payload   消息体，序列化为 JSON
     * @param deliverAt 期望投递时间（Asia/Shanghai 本地时间）；null 表示尽快投递
     * @return true 已登记；false 这个 msgKey 之前已经登记过（幂等）
     * @throws IllegalStateException 不在事务里调用
     */
    public boolean publishAt(String topic, String tag, String msgKey, Object payload, LocalDateTime deliverAt) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("MqOutbox 必须在业务事务里调用，保证消息与业务数据一起提交或回滚");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Long userId = LoginUser.current().map(LoginUser::userId).orElse(null);
        try {
            jdbc.sql("""
                    INSERT INTO sys_mq_outbox
                        (id, merchant_id, topic, tag, msg_key, payload, deliver_at, status, retry_count,
                         created_at, updated_at, created_by, updated_by)
                    VALUES (:id, :merchantId, :topic, :tag, :msgKey, :payload, :deliverAt, 'PENDING', 0,
                            :now, :now, :userId, :userId)
                    """)
                    .param("id", ids.nextId())
                    .param("merchantId", MerchantContext.get())
                    .param("topic", topic)
                    .param("tag", tag)
                    .param("msgKey", msgKey)
                    .param("payload", jsonMapper.writeValueAsString(payload))
                    .param("deliverAt", deliverAt)
                    .param("now", now)
                    .param("userId", userId)
                    .update();
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }
}
