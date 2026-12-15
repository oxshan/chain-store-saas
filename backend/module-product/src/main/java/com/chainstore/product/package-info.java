/**
 * M3 商品（复制模式，PRD R3）。
 *
 * <p>职责：分类、总部商品库（商品、SKU、加购项、图片）、C 端商品查询；下发 / 同步到门店副本。
 *
 * <p>错误码模块号：{@code 14}（6 位错误码 = 模块 2 位 + 类别 1 位 + 序号 3 位，见 docs/architecture/api-conventions.md 第 4 节）。
 *
 * <p>包结构按 CONVENTIONS.md 1.1：{@code api}（对外契约，其他模块只能依赖它）、{@code controller}、{@code service}
 * （{@code impl} 放实现与 api 的实现）、{@code mapper}（SQL 在 {@code resources/mapper/product}）、{@code model}、{@code dto}、
 * {@code bo}、{@code enums}、{@code convert}。
 * 表前缀：{@code prd_}。本模块只能读写这个前缀的表（ArchUnit 强制）。
 */
package com.chainstore.product;
