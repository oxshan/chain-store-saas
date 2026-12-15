package com.chainstore.payment.api;

import java.time.LocalDateTime;

/**
 * 下单参数。
 *
 * @param subMerchantId 商户在渠道侧的标识（微信子商户号）
 * @param payNo         支付单号，6–32 位，只能是数字、字母和 {@code _-|*}
 * @param description   商品描述，付款人账单里可见，不超过 127 个字符
 * @param totalAmount   订单金额，分，必须大于 0
 * @param notifyUrl     接收支付结果通知的完整地址，不能带参数
 * @param scene         支付场景
 * @param payerClientIp 付款人的客户端 IP；{@link PayScene#H5} 必填
 * @param payerOpenId   付款人的 openid；{@link PayScene#JSAPI} 必填
 * @param expireAt      支付结束时间（Asia/Shanghai），可空；过了这个时间付款人不能再支付（订单并不会自动关闭）
 * @param attach        自定义数据，通知和查单时原样返回，可空，不超过 128 个字符
 */
public record PrepayCommand(String subMerchantId, String payNo, String description, long totalAmount, String notifyUrl,
        PayScene scene, String payerClientIp, String payerOpenId, LocalDateTime expireAt, String attach) {

    /** H5 下单。 */
    public static PrepayCommand h5(String subMerchantId, String payNo, String description, long totalAmount, String notifyUrl,
            String payerClientIp, LocalDateTime expireAt) {
        return new PrepayCommand(subMerchantId, payNo, description, totalAmount, notifyUrl, PayScene.H5, payerClientIp, null,
                expireAt, null);
    }
}
