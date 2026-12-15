/**
 * 物流轨迹：快递 100 协议的客户端（订阅、实时查询）和推送回调的验签、解析。
 *
 * <p>这里只做协议层，不读写业务表。发货后订阅、回调入库、签收后自动确认收货在 F16 实现。
 */
package com.chainstore.fulfillment.internal.logistics;
