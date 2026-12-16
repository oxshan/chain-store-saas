package com.chainstore.payment.dto;

import com.chainstore.payment.api.PayScene;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端发起支付请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreatePaymentReqDTO {

    /** 支付级订单 ID（雪花 ID 字符串）。 */
    @NotBlank(message = "支付订单ID不能为空")
    @Pattern(regexp = "\\d+", message = "支付订单ID格式不正确")
    private String payOrderId;

    /** 支付场景，默认 H5。 */
    private PayScene scene;

    /** 支付完成后的站内回跳路径，仅允许本店铺路径 {@code /s/{shopCode}} 或 {@code /s/{shopCode}/...}。 */
    private String returnUrl;
}
