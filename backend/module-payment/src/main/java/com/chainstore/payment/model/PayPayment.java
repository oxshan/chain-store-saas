package com.chainstore.payment.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.PaymentStatus;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** M7 支付单（{@code pay_payment}），不设逻辑删除字段。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("pay_payment")
public class PayPayment extends MerchantEntity {

    /** 20 位全局唯一支付尝试单号，传给渠道作为 out_trade_no。 */
    private String payNo;

    /** 支付级订单 ID（ord_order.id, level = PAY）。 */
    private Long payOrderId;

    private PaymentChannelType channel;

    private PayScene scene;

    private String subMchid;

    /** 付款顾客 ID。 */
    private Long payerId;

    /** 应付金额（分）。 */
    private Long amount;

    /** 渠道实际扣款金额（分）。 */
    private Long paidAmount;

    /** 累计已退款金额（分）。 */
    private Long refundedAmount;

    private PaymentStatus status;

    private String prepayId;

    private String payUrl;

    private String channelTradeNo;

    private LocalDateTime expireAt;

    private LocalDateTime paidAt;

    private PaymentCloseReason closeReason;

    /** MySQL 存储生成列：仅 status = 'SUCCESS' 时等于 pay_order_id，绝不参与 INSERT/UPDATE。 */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private Long successOrderId;

    @Version
    private Integer version;
}
