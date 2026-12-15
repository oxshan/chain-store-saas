/**
 * M2 门店与库存点。
 *
 * <p>职责：门店与仓库（库存点）维护、营业时间、自提时间段与接单上限、店员归属。
 *
 * <p>错误码模块号：{@code 13}（6 位错误码 = 模块 2 位 + 类别 1 位 + 序号 3 位，见 docs/architecture/api-conventions.md 第 4 节）。
 *
 * <p>包结构：
 * <ul>
 *   <li>{@code api}：对外接口、DTO、错误码枚举，其他模块只能依赖这个包；</li>
 *   <li>{@code internal}：实现（实体、Mapper、Service 实现），其他模块禁止访问。</li>
 * </ul>
 * 表前缀：{@code store_}。本模块只能读写这个前缀的表，其他模块通过本模块 {@code api} 包里的接口读写（ArchUnit 强制）。
 */
package com.chainstore.store;
