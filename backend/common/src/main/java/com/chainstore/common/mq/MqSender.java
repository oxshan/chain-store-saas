package com.chainstore.common.mq;

/**
 * 消息发送。业务代码<b>不要</b>直接调用：业务里发消息一律走 {@link MqOutbox}（与业务同事务写入本地消息表，
 * 再由投递器发出），这样"数据库已提交但消息没发出"或"消息发了但事务回滚"都不会发生。
 */
public interface MqSender {

    /**
     * 同步发送，返回即表示消息队列已确认收到。
     *
     * @throws MqSendException 发送失败
     */
    void send(MqMessage message);
}
