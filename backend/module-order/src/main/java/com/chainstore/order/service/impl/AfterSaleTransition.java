package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_RECEIVE;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_RETURN;
import static com.chainstore.order.enums.AfterSaleStatus.PENDING_REVIEW;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static com.chainstore.order.enums.AfterSaleStatus.REJECTED;

import com.chainstore.common.error.BizException;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;

record AfterSaleTransition(AfterSaleStatus status, boolean initiateRefund) {

    static AfterSaleTransition start(AfterSaleType type) {
        return switch (type) {
            case REFUND_ONLY -> new AfterSaleTransition(REFUNDING, true);
            case RETURN_REFUND -> new AfterSaleTransition(PENDING_REVIEW, false);
            case null -> throw new BizException(ORDER_STATUS_CONFLICT);
        };
    }

    static AfterSaleTransition advance(AfterSaleType type, AfterSaleStatus current, AfterSaleEvent event) {
        if (type == null || current == null || event == null) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        AfterSaleStatus next = switch (event) {
            case APPROVE -> requireReturn(type, current, PENDING_REVIEW, PENDING_RETURN);
            case REJECT -> requireReturn(type, current, PENDING_REVIEW, REJECTED);
            case RETURN_SHIPMENT -> requireReturn(type, current, PENDING_RETURN, PENDING_RECEIVE);
            case CONFIRM_RECEIPT -> requireReturn(type, current, PENDING_RECEIVE, REFUNDING);
            case REJECT_RECEIPT -> requireReturn(type, current, PENDING_RECEIVE, REJECTED);
            case REFUND_PROCESSING, REFUND_FAILED, REFUND_SUCCESS -> {
                if (current != REFUNDING && current != REFUNDED) {
                    throw new BizException(ORDER_STATUS_CONFLICT);
                }
                yield event == AfterSaleEvent.REFUND_SUCCESS ? REFUNDED : current;
            }
        };
        return new AfterSaleTransition(next, next == REFUNDING && current != REFUNDING);
    }

    private static AfterSaleStatus requireReturn(AfterSaleType type, AfterSaleStatus current,
                                                AfterSaleStatus expected, AfterSaleStatus next) {
        if (type != AfterSaleType.RETURN_REFUND || current != expected) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        return next;
    }
}
