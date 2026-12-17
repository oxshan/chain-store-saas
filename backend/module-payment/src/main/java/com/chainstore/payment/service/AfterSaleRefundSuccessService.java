package com.chainstore.payment.service;

import java.time.LocalDateTime;
import java.util.Optional;

public interface AfterSaleRefundSuccessService {

    /** 仅返回当前商户已入账的指定售后退款时间。依赖核验结果的操作应在同一事务内完成。 */
    Optional<LocalDateTime> findRefundedAt(String refundNo, Long payOrderId, Long afterSaleId, Long expectedAmount);
}
