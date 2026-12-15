/**
 * M0 平台 / 商户管理。
 *
 * <p>职责：商户入驻申请与审核、商户停用、套餐与有效期。负责平台级表（商户、套餐）。
 *
 * <p>错误码模块号：{@code 11}（6 位错误码 = 模块 2 位 + 类别 1 位 + 序号 3 位，见 docs/architecture/api-conventions.md 第 4 节）。
 *
 * <p>包结构：
 * <ul>
 *   <li>{@code api}：对外接口、DTO、错误码枚举，其他模块只能依赖这个包；</li>
 *   <li>{@code internal}：实现（实体、Mapper、Service 实现），其他模块禁止访问。</li>
 * </ul>
 * 表前缀：{@code plat_}。本模块只能读写这个前缀的表，其他模块通过本模块 {@code api} 包里的接口读写（ArchUnit 强制）。
 */
package com.chainstore.platform;
