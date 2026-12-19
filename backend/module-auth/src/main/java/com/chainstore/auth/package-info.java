/**
 * M1 账号与权限。
 *
 * <p>职责：平台与商户两套登录入口、角色（老板 / 管理员 / 店长 / 店员）、门店数据权限、token 签发。
 *
 * <p>错误码模块号：{@code 12}（6 位错误码 = 模块 2 位 + 类别 1 位 + 序号 3 位，见 docs/architecture/api-conventions.md 第 4 节）。
 *
 * <p>包结构（CONVENTIONS.md 1.1）：
 * <ul>
 *   <li>{@code api}：对外接口、DTO、事件、错误码枚举，其他模块只能依赖这个包；</li>
 *   <li>{@code controller / service / mapper / model / dto / bo / enums / convert / config}：本模块内部实现，其他模块禁止访问。</li>
 * </ul>
 * 表前缀：{@code auth_}。本模块只能读写这个前缀的表，其他模块通过本模块 {@code api} 包里的接口读写（ArchUnit 强制）。
 */
package com.chainstore.auth;
