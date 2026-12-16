package com.chainstore.payment.bo;

import com.chainstore.payment.dto.WechatCallbackRspDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 微信支付回调处理结果（含 HTTP 状态码与微信规范应答体）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CallbackOutcomeBO {

    private int httpStatus;

    private WechatCallbackRspDTO body;

    public static CallbackOutcomeBO ok() {
        return new CallbackOutcomeBO(200, WechatCallbackRspDTO.success());
    }

    public static CallbackOutcomeBO badRequest(String message) {
        return new CallbackOutcomeBO(400, WechatCallbackRspDTO.fail(message));
    }

    public static CallbackOutcomeBO serverError(String message) {
        return new CallbackOutcomeBO(500, WechatCallbackRspDTO.fail(message));
    }
}
