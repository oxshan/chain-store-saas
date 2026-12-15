/**
 * M10 店铺装修。
 *
 * <p>职责：C 端店铺首页配置（轮播、分类入口、商品分组）。
 *
 * <p>错误码模块号：<b>尚未分配</b>。接口规范第 4.1 节的模块号表里还没有店铺装修，需要架构师补充后再定义错误码枚举。
 *
 * <p>包结构：
 * <ul>
 *   <li>{@code api}：对外接口、DTO、错误码枚举，其他模块只能依赖这个包；</li>
 *   <li>{@code internal}：实现（实体、Mapper、Service 实现），其他模块禁止访问。</li>
 * </ul>
 * 表前缀：{@code mall_}。本模块只能读写这个前缀的表，其他模块通过本模块 {@code api} 包里的接口读写（ArchUnit 强制）。
 */
package com.chainstore.mall;
