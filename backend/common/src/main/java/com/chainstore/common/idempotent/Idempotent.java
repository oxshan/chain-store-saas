package com.chainstore.common.idempotent;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标在 Controller 方法上：该接口必须带请求头 {@code Idempotency-Key}，24 小时内同一个 key 返回同一结果。
 * 创建订单、支付、退款、核销等写操作必须标注（api-conventions 第 6 节）。
 *
 * <p>这是接口层的防重；涉及资金、库存的业务仍然要有自己的业务唯一键（订单号、流水的 biz_no 等）做最终保障。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Idempotent {
}
