package com.chainstore.payment.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.payment.enums.RefundStatus;
import com.chainstore.payment.enums.RefundType;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** M7 退款单（{@code pay_refund}），不设逻辑删除字段。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("pay_refund")
public class PayRefund extends MerchantEntity {

    /** 20 位全局唯一退款单号，传给渠道作为 out_refund_no。 */
    private String refundNo;

    /** 关联支付单 ID（pay_payment.id）。 */
    private Long paymentId;

    /** 关联支付级订单 ID（ord_order.id, level = PAY）。 */
    private Long payOrderId;

    /** 售后单 ID（F15 售后退款填写；F12 重复支付 / 取消竞态自动原路退款为 null）。 */
    private Long afterSaleId;

    private String subMchid;

    private RefundType refundType;

    /** 退款金额（分）。 */
    private Long amount;

    private RefundStatus status;

    private String channelRefundNo;

    private String reason;

    private LocalDateTime refundedAt;

    @Version
    private Integer version;
}
