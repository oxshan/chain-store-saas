/**
 * M7 支付。
 *
 * <p>职责：支付渠道抽象 PaymentChannel（下单、查单、关单、退款、回调验签），第一期对接微信支付模拟服务。
 *
 * <p>错误码模块号：{@code 18}（6 位错误码 = 模块 2 位 + 类别 1 位 + 序号 3 位，见 docs/architecture/api-conventions.md 第 4 节）。
 *
 * <p>包结构遵循 {@code CONVENTIONS.md} 第 1.1 节：
 * <ul>
 *   <li>{@code api}：对外接口、DTO、错误码枚举，其他模块只能依赖这个包；</li>
 *   <li>{@code controller / service / service.impl / mapper / model / dto / bo / enums / convert / config / job}：本模块内部实现，其他模块禁止访问。</li>
 * </ul>
 * 表前缀：{@code pay_}。本模块只能读写这个前缀的表，其他模块通过本模块 {@code api} 包里的接口读写（ArchUnit 强制）。
 */
package com.chainstore.payment;
