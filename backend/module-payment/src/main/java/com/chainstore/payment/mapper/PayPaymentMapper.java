package com.chainstore.payment.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.model.PayPayment;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PayPaymentMapper extends BaseMapper<PayPayment> {

    PayPayment selectLatestByPayOrderId(@Param("payOrderId") long payOrderId);

    PayPayment selectLatestCreatedByPayOrderId(@Param("payOrderId") long payOrderId);

    PayPayment selectByPayNo(@Param("payNo") String payNo);

    PayPayment lockByPayNo(@Param("payNo") String payNo);

    PayPayment selectSuccessByPayOrderId(@Param("payOrderId") long payOrderId);

    PayPayment lockSuccessByPayOrderId(@Param("payOrderId") long payOrderId);

    int updatePrepayResult(
            @Param("id") long id,
            @Param("prepayId") String prepayId,
            @Param("payUrl") String payUrl,
            @Param("updatedAt") LocalDateTime updatedAt);

    int markSuccessCas(
            @Param("merchantId") long merchantId,
            @Param("id") long id,
            @Param("expectedAmount") long expectedAmount,
            @Param("paidAmount") long paidAmount,
            @Param("channelTradeNo") String channelTradeNo,
            @Param("paidAt") LocalDateTime paidAt,
            @Param("updatedAt") LocalDateTime updatedAt);

    int markClosedFromCreated(
            @Param("id") long id,
            @Param("closeReason") PaymentCloseReason closeReason,
            @Param("paidAmount") Long paidAmount,
            @Param("channelTradeNo") String channelTradeNo,
            @Param("paidAt") LocalDateTime paidAt,
            @Param("updatedAt") LocalDateTime updatedAt);

    int addRefundedAmountCas(
            @Param("id") long id,
            @Param("deltaAmount") long deltaAmount,
            @Param("expectedVersion") int expectedVersion,
            @Param("updatedAt") LocalDateTime updatedAt);

    /**
     * 微信异步回调入口还没有商户上下文，按全局唯一 {@code pay_no} 只读反查所属商户 ID，
     * 查到后立即切入 {@code MerchantContext.callAs(merchantId, ...)} 执行后续业务。
     */
    @InterceptorIgnore(tenantLine = "true")
    PayPayment selectMerchantLookupByPayNo(@Param("payNo") String payNo);

    /**
     * 定时查单补偿任务扫描全平台超时未回调的 {@code CREATED} 支付单（只读），
     * 逐笔取出 {@code merchant_id} 后立即切入 {@code MerchantContext.callAs(merchantId, ...)} 同步。
     */
    @InterceptorIgnore(tenantLine = "true")
    List<PayPayment> selectCreatedForReconcile(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
