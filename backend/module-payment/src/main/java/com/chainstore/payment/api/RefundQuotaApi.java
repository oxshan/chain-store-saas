package com.chainstore.payment.api;

import com.chainstore.payment.api.dto.RefundQuotaDTO;
import java.util.Optional;

public interface RefundQuotaApi {

    /**
     * 查询当前商户 PAY 单唯一成功支付的额度。无成功支付时（含零元跳过支付）返回空。
     * 预览不占用额度，也不授权退款。实际退款须在写事务中并发受控地重新校验。
     */
    Optional<RefundQuotaDTO> findByPayOrderId(long payOrderId);
}
