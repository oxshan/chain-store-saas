package com.chainstore.mock.wechatpay.dto;

import lombok.Data;

/** 收银台页面展示的订单信息。 */
@Data
public class CashierOrderRspDTO {

    private String merchantName;
    private long totalAmount;
    private String description;
    private String outTradeNo;
    private String subMchid;
    private String prepayId;
    private String tradeState;
    private boolean expired;
}
