/**
 * M6 自提核销 + M6b 快递发货 · 对外 API。
 *
 * <p>放本模块对其他模块暴露的接口、DTO、事件与错误码枚举（实现 {@code com.chainstore.common.error.ErrorCode}，模块号 {@code 17}）。
 * 其他模块只允许依赖这个包；以后本模块独立部署时，把这里的接口换成 RPC 即可。
 */
package com.chainstore.fulfillment.api;
