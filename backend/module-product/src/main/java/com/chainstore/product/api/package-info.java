/**
 * M3 商品 · 对外 API。
 *
 * <p>放本模块对其他模块暴露的接口、DTO、事件与错误码枚举（实现 {@code com.chainstore.common.error.ErrorCode}，模块号 {@code 14}）。
 *
 * <p>本模块还要实现别的模块定义的扩展点：{@code fulfillment.api.FreightTemplateUsageChecker}（统计绑定某运费模板的商品数，
 * 只要还有总部商品或门店副本引用就必须 &gt; 0，避免删掉副本还在用的模板）、{@code platform.api.PlanUsageProvider}（PRODUCTS，只统计总部商品）。
 * 其他模块只允许依赖这个包；以后本模块独立部署时，把这里的接口换成 RPC 即可。
 */
package com.chainstore.product.api;
