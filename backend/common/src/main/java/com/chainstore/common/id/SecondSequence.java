package com.chainstore.common.id;

/** 订单号里"同一秒内的序列"的来源。多实例部署必须用所有实例共享的实现（Redis）。 */
@FunctionalInterface
public interface SecondSequence {

    /**
     * @param second 14 位时间 {@code yyyyMMddHHmmss}
     * @return 这一秒内从 1 开始递增的序号
     */
    long next(String second);
}
