package com.chainstore.order.enums;

/**
 * 未支付超时取消处理结果，供 F13 延时消息消费与兜底扫描精准决定 ack 或重试。
 */
public enum TimeoutCancelOutcome {
    /** 超时取消执行成功（含订单本已处于 CANCELED 态的幂等返回）。 */
    CANCELED,
    /** 订单已进入不可取消终态（如已支付含 0 元单）或不存在，无需重试。 */
    ALREADY_TERMINAL,
    /** 订单尚未到达 expired_at，消息提前到达，保留后续重试或兜底处理机会。 */
    NOT_YET_EXPIRED,
    /** 并发状态冲突，需要重新读取状态后重试。 */
    CONFLICT_RETRY
}
