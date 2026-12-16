package com.chainstore.payment.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import com.chainstore.payment.model.PayRefund;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PayRefundMapper extends BaseMapper<PayRefund> {

    PayRefund selectByRefundNo(@Param("refundNo") String refundNo);

    PayRefund lockByRefundNo(@Param("refundNo") String refundNo);

    List<PayRefund> lockByAfterSaleId(@Param("afterSaleId") long afterSaleId);

    List<PayRefund> lockPendingAfterSales(@Param("paymentId") long paymentId);

    int claimAfterSale(@Param("id") long id, @Param("version") int version,
            @Param("retryBefore") LocalDateTime retryBefore, @Param("now") LocalDateTime now);

    PayRefund selectAutoRefundByPaymentIdAndType(
            @Param("paymentId") long paymentId,
            @Param("refundType") RefundType refundType);

    int updateChannelRefundAccepted(
            @Param("id") long id,
            @Param("channelRefundNo") String channelRefundNo,
            @Param("updatedAt") LocalDateTime updatedAt);

    int updateRefundResultCas(
            @Param("id") long id,
            @Param("status") RefundStatus status,
            @Param("channelRefundNo") String channelRefundNo,
            @Param("refundedAt") LocalDateTime refundedAt,
            @Param("updatedAt") LocalDateTime updatedAt);

    /**
     * 微信退款异步回调入口还没有商户上下文，按全局唯一 {@code refund_no} 只读反查所属商户 ID，
     * 查到后立即切入 {@code MerchantContext.callAs(merchantId, ...)} 执行后续业务。
     */
    @InterceptorIgnore(tenantLine = "true")
    PayRefund selectMerchantLookupByRefundNo(@Param("refundNo") String refundNo);
}
