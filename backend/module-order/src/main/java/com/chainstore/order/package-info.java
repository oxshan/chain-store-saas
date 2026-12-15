/**
 * M5 订单。
 *
 * <p>职责：下单、订单状态流转（快递 / 自提）、超时取消、自动确认收货、退款与售后。
 *
 * <p>错误码模块号：{@code 16}（6 位错误码 = 模块 2 位 + 类别 1 位 + 序号 3 位，见 docs/architecture/api-conventions.md 第 4 节）。
 *
 * <p>包结构：
 * <ul>
 *   <li>{@code api}：对外接口、DTO、错误码枚举，其他模块只能依赖这个包；</li>
 *   <li>{@code internal}：实现（实体、Mapper、Service 实现），其他模块禁止访问。</li>
 * </ul>
 * 表前缀：{@code ord_}。本模块只能读写这个前缀的表，其他模块通过本模块 {@code api} 包里的接口读写（ArchUnit 强制）。
 */
package com.chainstore.order;
