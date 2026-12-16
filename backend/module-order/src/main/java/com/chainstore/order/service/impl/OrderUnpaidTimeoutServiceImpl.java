package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_CANCEL_NOT_ALLOWED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_EXPIRED;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderLifecycleApi;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 未支付订单超时取消处理服务实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderUnpaidTimeoutServiceImpl implements OrderUnpaidTimeoutService {

    private static final String CANCEL_REASON_TIMEOUT = "TIMEOUT";

    private final OrderLifecycleApi orderLifecycleApi;

    @Override
    public TimeoutCancelOutcome handleUnpaidTimeout(long merchantId, long payOrderId) {
        return MerchantContext.callAs(merchantId, () -> {
            try {
                orderLifecycleApi.cancelUnpaid(
                        payOrderId, CANCEL_REASON_TIMEOUT, OrderTimerConvert.OPERATOR_TYPE_SYSTEM, null);
                return TimeoutCancelOutcome.CANCELED;
            } catch (BizException ex) {
                ErrorCode errorCode = ex.errorCode();
                if (errorCode == ORDER_CANCEL_NOT_ALLOWED || errorCode == ORDER_NOT_FOUND) {
                    log.debug("未支付超时取消忽略终态/不存在订单: merchantId={}, payOrderId={}, code={}",
                            merchantId, payOrderId, errorCode);
                    return TimeoutCancelOutcome.ALREADY_TERMINAL;
                }
                if (errorCode == ORDER_NOT_EXPIRED) {
                    log.debug("未支付超时取消消息提前到达，暂不取消: merchantId={}, payOrderId={}",
                            merchantId, payOrderId);
                    return TimeoutCancelOutcome.NOT_YET_EXPIRED;
                }
                if (errorCode == ORDER_STATUS_CONFLICT) {
                    log.warn("未支付超时取消遇到并发状态冲突，等待重试: merchantId={}, payOrderId={}",
                            merchantId, payOrderId);
                    return TimeoutCancelOutcome.CONFLICT_RETRY;
                }
                throw ex;
            }
        });
    }
}
