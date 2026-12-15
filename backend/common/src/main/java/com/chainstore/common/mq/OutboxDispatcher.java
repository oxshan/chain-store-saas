package com.chainstore.common.mq;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 本地消息表的投递端：扫描到期的 PENDING 消息发到 RocketMQ，成功标记 SENT，失败累加重试次数。
 *
 * <ul>
 *   <li><b>延时</b>：{@code deliver_at} 未到的消息留在表里不投递，到期后作为普通消息发出；
 *       延时时长没有上限（RocketMQ 自身的定时消息有最大时长限制），精度等于扫描间隔。</li>
 *   <li><b>重试</b>：失败后按 2^n 秒退避（最长 5 分钟），超过最大次数标记 FAILED，不再自动重试。</li>
 *   <li><b>多实例</b>：用 {@code FOR UPDATE SKIP LOCKED} 领取，多个实例不会重复领同一条。</li>
 *   <li><b>语义</b>：至少一次。发送成功但标记 SENT 前宕机会重发，消费端必须幂等。</li>
 * </ul>
 */
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Supplier<MqSender> senderSupplier;
    private final OutboxProperties properties;
    private final Clock clock;

    public OutboxDispatcher(JdbcClient jdbc, TransactionTemplate transaction, Supplier<MqSender> senderSupplier,
            OutboxProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.senderSupplier = senderSupplier;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 投递一批到期消息。
     *
     * @return 本次成功投递的条数；没有可用的消息发送端（未配置 RocketMQ）时什么都不做，返回 0
     */
    public int dispatchDue() {
        MqSender sender = senderSupplier.get();
        if (sender == null) {
            return 0;
        }
        Integer sent = transaction.execute(status -> {
            LocalDateTime now = LocalDateTime.now(clock);
            List<Row> rows = jdbc.sql("""
                    SELECT id, topic, tag, msg_key, payload, retry_count
                    FROM sys_mq_outbox
                    WHERE status = 'PENDING'
                      AND (deliver_at IS NULL OR deliver_at <= :now)
                      AND (retry_count = 0
                           OR updated_at <= TIMESTAMPADD(SECOND, -LEAST(POW(2, retry_count), 300), :now))
                    ORDER BY id
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                    """)
                    .param("now", now)
                    .param("limit", properties.batchSize())
                    .query((rs, i) -> new Row(rs.getLong("id"), rs.getString("topic"), rs.getString("tag"),
                            rs.getString("msg_key"), rs.getString("payload"), rs.getInt("retry_count")))
                    .list();
            int count = 0;
            for (Row row : rows) {
                if (deliver(sender, row, now)) {
                    count++;
                }
            }
            return count;
        });
        return sent == null ? 0 : sent;
    }

    private boolean deliver(MqSender sender, Row row, LocalDateTime now) {
        try {
            sender.send(new MqMessage(row.topic(), row.tag(), row.msgKey(), row.payload()));
        } catch (RuntimeException e) {
            int retries = row.retryCount() + 1;
            boolean giveUp = retries > properties.maxRetries();
            if (giveUp) {
                log.error("消息投递失败且已达最大重试次数，标记 FAILED id={} msgKey={}", row.id(), row.msgKey(), e);
            } else {
                log.warn("消息投递失败，稍后重试 id={} msgKey={} retry={}: {}", row.id(), row.msgKey(), retries, e.toString());
            }
            jdbc.sql("UPDATE sys_mq_outbox SET status = :status, retry_count = :retries, updated_at = :now WHERE id = :id")
                    .param("status", giveUp ? "FAILED" : "PENDING")
                    .param("retries", retries)
                    .param("now", now)
                    .param("id", row.id())
                    .update();
            return false;
        }
        jdbc.sql("UPDATE sys_mq_outbox SET status = 'SENT', updated_at = :now WHERE id = :id")
                .param("now", now)
                .param("id", row.id())
                .update();
        return true;
    }

    private record Row(long id, String topic, String tag, String msgKey, String payload, int retryCount) {
    }
}
