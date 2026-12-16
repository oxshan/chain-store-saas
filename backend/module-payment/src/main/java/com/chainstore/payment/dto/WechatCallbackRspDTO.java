package com.chainstore.payment.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 微信支付 APIv3 异步通知应答体。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WechatCallbackRspDTO {

    private String code;

    private String message;

    public static WechatCallbackRspDTO success() {
        return new WechatCallbackRspDTO("SUCCESS", "成功");
    }

    public static WechatCallbackRspDTO fail(String message) {
        return new WechatCallbackRspDTO("FAIL", message);
    }
}
