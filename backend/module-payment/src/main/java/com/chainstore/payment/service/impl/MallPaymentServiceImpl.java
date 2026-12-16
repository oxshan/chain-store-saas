package com.chainstore.payment.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.api.dto.PayOrderStatusDTO;
import com.chainstore.order.api.dto.PayOrderSummaryDTO;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.config.PaymentNoGenerator;
import com.chainstore.payment.convert.PaymentConvert;
import com.chainstore.payment.dto.CreatePaymentReqDTO;
import com.chainstore.payment.dto.CreatePaymentRspDTO;
import com.chainstore.payment.dto.PaymentStatusRspDTO;
import com.chainstore.payment.enums.PaymentChannelType;
import com.chainstore.payment.enums.PaymentCloseReason;
import com.chainstore.payment.enums.PaymentStatus;
import com.chainstore.payment.internal.wechat.SubMerchantRegistrar;
import com.chainstore.payment.internal.wechat.WechatPayProperties;
import com.chainstore.payment.mapper.PayPaymentMapper;
import com.chainstore.payment.model.PayPayment;
import com.chainstore.payment.service.MallPaymentService;
import com.chainstore.payment.service.PaymentSettlementService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.SubMerchantQueryApi;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class MallPaymentServiceImpl implements MallPaymentService {

    private static final String MOCK_SUB_MCHID_PREFIX = "MOCK-";

    private final MerchantApi merchantApi;
    private final SubMerchantQueryApi subMerchantQueryApi;
    private final OrderPayApi orderPayApi;
    private final PayPaymentMapper payments;
    private final PaymentSettlementService settlementService;
    private final PaymentNoGenerator payNoGenerator;
    private final ObjectProvider<PaymentChannel> paymentChannelProvider;
    private final SubMerchantRegistrar subMerchantRegistrar;
    private final WechatPayProperties wechatPayProperties;
    private final Clock clock;

    public MallPaymentServiceImpl(
            MerchantApi merchantApi,
            SubMerchantQueryApi subMerchantQueryApi,
            OrderPayApi orderPayApi,
            PayPaymentMapper payments,
            PaymentSettlementService settlementService,
            @Qualifier("payNoGenerator") PaymentNoGenerator payNoGenerator,
            ObjectProvider<PaymentChannel> paymentChannelProvider,
            SubMerchantRegistrar subMerchantRegistrar,
            WechatPayProperties wechatPayProperties,
            Clock clock) {
        this.merchantApi = merchantApi;
        this.subMerchantQueryApi = subMerchantQueryApi;
        this.orderPayApi = orderPayApi;
        this.payments = payments;
        this.settlementService = settlementService;
        this.payNoGenerator = payNoGenerator;
        this.paymentChannelProvider = paymentChannelProvider;
        this.subMerchantRegistrar = subMerchantRegistrar;
        this.wechatPayProperties = wechatPayProperties;
        this.clock = clock;
    }

    @Override
    public CreatePaymentRspDTO createPayment(
            String shopCode, long customerId, CreatePaymentReqDTO request, String clientIp) {
        long payOrderId = parseOrderId(request.getPayOrderId());
        PayScene scene = request.getScene() == null ? PayScene.H5 : request.getScene();
        if (scene != PayScene.H5) {
            throw new BizException(PaymentErrorCode.CHANNEL_REQUEST_REJECTED, "当前仅支持 H5 支付场景");
        }
        String validatedReturnUrl = validateReturnUrl(shopCode, request.getReturnUrl());
        MerchantInfo shop = merchantApi.requireOpenShop(shopCode);
        long startNanos = System.nanoTime();

        return MerchantContext.callAs(shop.id(), () -> {
            PayOrderSummaryDTO summary = orderPayApi.getPayOrderForPayment(payOrderId);
            String subMchid = subMerchantQueryApi.requireSubMchid(shop.id());
            if (subMchid == null || subMchid.isBlank()) {
                throw new BizException(PaymentErrorCode.SUB_MERCHANT_NOT_CONFIGURED);
            }
            if (wechatPayProperties.mockSubMerchant() && subMchid.startsWith(MOCK_SUB_MCHID_PREFIX)) {
                subMerchantRegistrar.ensureRegistered(subMchid, shop.name());
            }

            PaymentChannel channel = paymentChannelProvider.getIfAvailable();
            if (channel == null) {
                throw new BizException(PaymentErrorCode.CHANNEL_UNAVAILABLE);
            }

            String payNo = payNoGenerator.next();
            PaymentChannelType channelType = wechatPayProperties.mockSubMerchant()
                    ? PaymentChannelType.WECHAT_MOCK
                    : PaymentChannelType.WECHAT_PARTNER;

            PayPayment payment = new PayPayment();
            payment.setPayNo(payNo);
            payment.setPayOrderId(summary.getPayOrderId());
            payment.setChannel(channelType);
            payment.setScene(scene);
            payment.setSubMchid(subMchid);
            payment.setPayerId(customerId);
            payment.setAmount(summary.getPayAmount());
            payment.setRefundedAmount(0L);
            payment.setStatus(PaymentStatus.CREATED);
            payment.setExpireAt(summary.getExpiredAt());
            payment.setVersion(0);
            payments.insert(payment);

            PrepayCommand command = PrepayCommand.h5(
                    subMchid,
                    payNo,
                    buildDescription(shop.name(), summary.getPayOrderNo()),
                    summary.getPayAmount(),
                    wechatPayProperties.notifyUrl(),
                    normalizeClientIp(clientIp),
                    summary.getExpiredAt());
            PrepayResult prepayResult = channel.prepay(command);

            payments.updatePrepayResult(
                    payment.getId(),
                    prepayResult.prepayId(),
                    prepayResult.payUrl(),
                    LocalDateTime.now(clock));

            String finalPayUrl = appendReturnUrl(prepayResult.payUrl(), validatedReturnUrl);
            long costMs = (System.nanoTime() - startNanos) / 1_000_000L;
            log.info("payment.create merchantId={} payOrderId={} payNo={} amount={} scene={} costMs={} result=SUCCESS",
                    shop.id(), summary.getPayOrderId(), payNo, summary.getPayAmount(), scene, costMs);
            return PaymentConvert.toCreatePaymentRsp(payment, summary, finalPayUrl);
        });
    }

    @Override
    public PaymentStatusRspDTO getPaymentStatus(String shopCode, long customerId, long payOrderId, boolean sync) {
        MerchantInfo shop = merchantApi.requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.id(), () -> {
            PayOrderStatusDTO orderStatus = orderPayApi.getPayOrderStatus(payOrderId);
            PayPayment latest = payments.selectLatestByPayOrderId(payOrderId);

            if (orderStatus.getStatus() == OrderStatus.CREATED && sync) {
                PaymentChannel channel = paymentChannelProvider.getIfAvailable();
                PayPayment createdAttempt = (latest != null && latest.getStatus() == PaymentStatus.CREATED)
                        ? latest
                        : payments.selectLatestCreatedByPayOrderId(payOrderId);
                if (channel != null && createdAttempt != null) {
                    boolean synced = syncFromChannel(shop.id(), channel, createdAttempt);
                    if (synced) {
                        orderStatus = orderPayApi.getPayOrderStatus(payOrderId);
                        latest = payments.selectLatestByPayOrderId(payOrderId);
                    }
                }
            }

            return PaymentConvert.toPaymentStatusRsp(orderStatus, latest);
        });
    }

    private boolean syncFromChannel(long merchantId, PaymentChannel channel, PayPayment attempt) {
        try {
            ChannelOrder channelOrder = channel.queryOrder(attempt.getSubMchid(), attempt.getPayNo());
            if (channelOrder == null || channelOrder.status() == null) {
                return false;
            }
            if (channelOrder.status() == ChannelTradeStatus.PAID) {
                settlementService.settlePaidPayment(merchantId, channelOrder);
                return true;
            }
            if (channelOrder.status() == ChannelTradeStatus.CLOSED) {
                payments.markClosedFromCreated(
                        attempt.getId(), PaymentCloseReason.TIMEOUT, null, null, null, LocalDateTime.now(clock));
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            log.warn("payment.status.sync_degraded merchantId={} payOrderId={} payNo={} err={}",
                    merchantId, attempt.getPayOrderId(), attempt.getPayNo(), e.getMessage());
            return false;
        }
    }

    static String validateReturnUrl(String shopCode, String returnUrl) {
        if (returnUrl == null || returnUrl.isBlank()) {
            return null;
        }
        String trimmed = returnUrl.trim();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == 0x7F || c == '\\' || c == '@') {
                throw new BizException(PaymentErrorCode.INVALID_RETURN_URL);
            }
        }
        if (trimmed.contains("..") || trimmed.contains("//")) {
            throw new BizException(PaymentErrorCode.INVALID_RETURN_URL);
        }
        String prefix = "/s/" + shopCode;
        if (!trimmed.startsWith(prefix)) {
            throw new BizException(PaymentErrorCode.INVALID_RETURN_URL);
        }
        if (trimmed.length() > prefix.length()) {
            char next = trimmed.charAt(prefix.length());
            if (next != '/' && next != '?' && next != '#') {
                throw new BizException(PaymentErrorCode.INVALID_RETURN_URL);
            }
        }
        return trimmed;
    }

    static String appendReturnUrl(String rawPayUrl, String returnUrl) {
        if (rawPayUrl == null || returnUrl == null) {
            return rawPayUrl;
        }
        String separator = rawPayUrl.contains("?") ? "&" : "?";
        return rawPayUrl + separator + "redirect_url=" + URLEncoder.encode(returnUrl, StandardCharsets.UTF_8);
    }

    private static long parseOrderId(String payOrderId) {
        try {
            long value = Long.parseLong(payOrderId);
            if (value <= 0) {
                throw new BizException(CommonErrorCode.PARAM_INVALID);
            }
            return value;
        } catch (NumberFormatException e) {
            throw new BizException(CommonErrorCode.PARAM_INVALID);
        }
    }

    private static String buildDescription(String shopName, String payOrderNo) {
        String prefix = (shopName == null || shopName.isBlank()) ? "门店订单" : shopName.trim();
        String full = prefix + "-订单" + payOrderNo;
        return full.length() <= 127 ? full : full.substring(0, 127);
    }

    private static String normalizeClientIp(String clientIp) {
        if (clientIp == null || clientIp.isBlank() || "::1".equals(clientIp) || "0:0:0:0:0:0:0:1".equals(clientIp)) {
            return "127.0.0.1";
        }
        return clientIp.trim();
    }
}
