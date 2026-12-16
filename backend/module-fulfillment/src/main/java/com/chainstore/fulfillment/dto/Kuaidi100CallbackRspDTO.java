package com.chainstore.fulfillment.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 快递 100 异步推送回调应答体（协议规定格式，不包在 ApiResponse 里）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Kuaidi100CallbackRspDTO {

    private boolean result;
    private String returnCode;
    private String message;

    public static Kuaidi100CallbackRspDTO ok() {
        return new Kuaidi100CallbackRspDTO(true, "200", "成功");
    }

    public static Kuaidi100CallbackRspDTO invalidSignature() {
        return new Kuaidi100CallbackRspDTO(false, "400", "验签失败");
    }

    public static Kuaidi100CallbackRspDTO serverError() {
        return new Kuaidi100CallbackRspDTO(false, "500", "服务器错误");
    }
}
