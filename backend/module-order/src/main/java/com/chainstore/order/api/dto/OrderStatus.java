package com.chainstore.order.api.dto;

/** 三级订单共用的主状态（数据模型 M5）。 */
public enum OrderStatus {
    CREATED,
    PAID,
    SHIPPED,
    RECEIVED,
    COMPLETED,
    CANCELED,
    CLOSED
}
