package com.chainstore.payment.convert;

import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import com.chainstore.payment.dto.CreatePaymentRspDTO;
import com.chainstore.payment.dto.PaymentStatusRspDTO;
import com.chainstore.payment.enums.PaymentPollState;
import com.chainstore.payment.model.PayPayment;

/** 支付模块实体与 DTO 转换。 */
public final class PaymentConvert {

    private PaymentConvert() {
    }

    public static CreatePaymentRspDTO toCreatePaymentRsp(
            PayPayment payment, PayOrderSummaryDTO summary, String finalPayUrl) {
        return CreatePaymentRspDTO.builder()
                .paymentId(payment.getId())
                .payNo(payment.getPayNo())
                .payOrderId(summary.getPayOrderId())
                .payOrderNo(summary.getPayOrderNo())
                .amount(payment.getAmount())
                .status(payment.getStatus())
                .payUrl(finalPayUrl)
                .expireAt(payment.getExpireAt())
                .build();
    }

    public static PaymentStatusRspDTO toPaymentStatusRsp(PayOrderStatusDTO orderStatus, PayPayment latestPayment) {
        return PaymentStatusRspDTO.builder()
                .pollState(toPollState(orderStatus.getStatus()))
                .payOrderId(orderStatus.getPayOrderId())
                .payOrderNo(orderStatus.getPayOrderNo())
                .shopOrderId(orderStatus.getShopOrderId())
                .shopOrderNo(orderStatus.getShopOrderNo())
                .orderStatus(orderStatus.getStatus())
                .payAmount(orderStatus.getPayAmount())
                .expiredAt(orderStatus.getExpiredAt())
                .paidAt(orderStatus.getPaidAt())
                .fulfillmentType(orderStatus.getFulfillmentType())
                .pickupLocationName(orderStatus.getPickupLocationName())
                .pickupDate(orderStatus.getPickupDate())
                .pickupSlotStart(orderStatus.getPickupSlotStart())
                .pickupSlotEnd(orderStatus.getPickupSlotEnd())
                .expectedShipDate(orderStatus.getExpectedShipDate())
                .latestPaymentStatus(latestPayment == null ? null : latestPayment.getStatus())
                .latestPayNo(latestPayment == null ? null : latestPayment.getPayNo())
                .build();
    }

    public static PaymentPollState toPollState(OrderStatus orderStatus) {
        if (orderStatus == null || orderStatus == OrderStatus.CREATED) {
            return PaymentPollState.PENDING;
        }
        return switch (orderStatus) {
            case PAID, SHIPPED, RECEIVED, COMPLETED -> PaymentPollState.SUCCESS;
            case CANCELED, CLOSED -> PaymentPollState.CLOSED;
            default -> PaymentPollState.PENDING;
        };
    }
}
