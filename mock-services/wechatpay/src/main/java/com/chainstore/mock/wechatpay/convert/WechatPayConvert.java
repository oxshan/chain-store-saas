package com.chainstore.mock.wechatpay.convert;

import com.chainstore.mock.wechatpay.WechatPayApplication;
import com.chainstore.mock.wechatpay.dto.CashierOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.NotificationRspDTO;
import com.chainstore.mock.wechatpay.dto.NotifyAttemptRspDTO;
import com.chainstore.mock.wechatpay.dto.PayOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.PayRefundRspDTO;
import com.chainstore.mock.wechatpay.dto.SubMerchantRspDTO;
import com.chainstore.mock.wechatpay.model.Notification;
import com.chainstore.mock.wechatpay.model.NotifyAttempt;
import com.chainstore.mock.wechatpay.model.PayOrder;
import com.chainstore.mock.wechatpay.model.PayRefund;
import com.chainstore.mock.wechatpay.model.SubMerchant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

public final class WechatPayConvert {

    private static final DateTimeFormatter RFC3339 = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private WechatPayConvert() {
    }

    /** RFC 3339，例如 {@code 2026-12-15T16:30:00+08:00}。 */
    public static String rfc3339(LocalDateTime time) {
        return time == null ? null : time.truncatedTo(ChronoUnit.SECONDS).atZone(WechatPayApplication.ZONE).toOffsetDateTime().format(RFC3339);
    }

    public static SubMerchantRspDTO toSubMerchantRsp(SubMerchant m) {
        SubMerchantRspDTO dto = new SubMerchantRspDTO();
        dto.setSubMchid(m.getSubMchid());
        dto.setName(m.getName());
        dto.setCreatedAt(m.getCreatedAt());
        return dto;
    }

    public static PayOrderRspDTO toOrderRsp(PayOrder o) {
        PayOrderRspDTO dto = new PayOrderRspDTO();
        dto.setSubMchid(o.getSubMchid());
        dto.setOutTradeNo(o.getOutTradeNo());
        dto.setTransactionId(o.getTransactionId());
        dto.setPrepayId(o.getPrepayId());
        dto.setTradeType(o.getTradeType());
        dto.setTradeState(o.getTradeState());
        dto.setDescription(o.getDescription());
        dto.setTotalAmount(o.getTotal());
        dto.setRefundedAmount(o.getRefunded() == null ? 0L : o.getRefunded());
        dto.setCreatedAt(o.getCreatedAt());
        return dto;
    }

    public static CashierOrderRspDTO toCashierOrderRsp(PayOrder o, String merchantName, boolean expired) {
        CashierOrderRspDTO dto = new CashierOrderRspDTO();
        dto.setMerchantName(merchantName);
        dto.setTotalAmount(o.getTotal());
        dto.setDescription(o.getDescription());
        dto.setOutTradeNo(o.getOutTradeNo());
        dto.setSubMchid(o.getSubMchid());
        dto.setPrepayId(o.getPrepayId());
        dto.setTradeState(o.getTradeState());
        dto.setExpired(expired);
        return dto;
    }

    public static PayRefundRspDTO toRefundRsp(PayRefund r) {
        PayRefundRspDTO dto = new PayRefundRspDTO();
        dto.setSubMchid(r.getSubMchid());
        dto.setOutRefundNo(r.getOutRefundNo());
        dto.setOutTradeNo(r.getOutTradeNo());
        dto.setReason(r.getReason());
        dto.setRefundAmount(r.getRefund());
        dto.setTotalAmount(r.getTotal());
        dto.setStatus(r.getStatus());
        dto.setCreatedAt(r.getCreatedAt());
        return dto;
    }

    public static NotificationRspDTO toNotificationRsp(Notification n) {
        NotificationRspDTO dto = new NotificationRspDTO();
        dto.setId(n.getId());
        dto.setNotifyId(n.getNotifyId());
        dto.setEventType(n.getEventType());
        dto.setBizNo(n.getBizNo());
        dto.setSubMchid(n.getSubMchid());
        dto.setBody(n.getBody());
        dto.setPlainResource(n.getPlainResource());
        dto.setStatus(n.getStatus());
        dto.setNextAttemptAt(n.getNextAttemptAt());
        dto.setCreatedAt(n.getCreatedAt());
        return dto;
    }

    public static NotifyAttemptRspDTO toAttemptRsp(NotifyAttempt a) {
        NotifyAttemptRspDTO dto = new NotifyAttemptRspDTO();
        dto.setManual(Boolean.TRUE.equals(a.getManual()));
        dto.setRequestHeaders(a.getRequestHeaders());
        dto.setResponseStatus(a.getResponseStatus());
        dto.setResponseBody(a.getResponseBody());
        dto.setError(a.getError());
        dto.setSuccess(Boolean.TRUE.equals(a.getSuccess()));
        dto.setDurationMs(a.getDurationMs() == null ? 0 : a.getDurationMs());
        dto.setCreatedAt(a.getCreatedAt());
        return dto;
    }

    /** 查单应答，也是支付成功通知里 resource 的明文。 */
    public static Map<String, Object> toOrderView(PayOrder o) {
        boolean paid = o.getTransactionId() != null;
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("sp_appid", o.getSpAppid());
        view.put("sp_mchid", o.getSpMchid());
        if (o.getSubAppid() != null) {
            view.put("sub_appid", o.getSubAppid());
        }
        view.put("sub_mchid", o.getSubMchid());
        view.put("out_trade_no", o.getOutTradeNo());
        if (paid) {
            view.put("transaction_id", o.getTransactionId());
        }
        view.put("trade_type", o.getTradeType());
        view.put("trade_state", o.getTradeState());
        view.put("trade_state_desc", switch (o.getTradeState()) {
            case "SUCCESS" -> "支付成功";
            case "REFUND" -> "订单发生过退款，退款详情请查询退款单";
            case "CLOSED" -> "订单已关闭";
            default -> "订单未支付";
        });
        if (paid) {
            view.put("bank_type", "OTHERS");
        }
        if (o.getAttach() != null) {
            view.put("attach", o.getAttach());
        }
        if (paid) {
            view.put("success_time", rfc3339(o.getSuccessTime()));
            Map<String, Object> payer = new LinkedHashMap<>();
            payer.put("sp_openid", o.getPayerOpenid());
            view.put("payer", payer);
        }
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", o.getTotal());
        if (paid) {
            amount.put("payer_total", o.getTotal());
        }
        amount.put("currency", "CNY");
        if (paid) {
            amount.put("payer_currency", "CNY");
        }
        view.put("amount", amount);
        return view;
    }

    /** 申请退款 / 查询退款的应答。 */
    public static Map<String, Object> toRefundView(PayRefund r) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("refund_id", r.getRefundId());
        view.put("out_refund_no", r.getOutRefundNo());
        view.put("transaction_id", r.getTransactionId());
        view.put("out_trade_no", r.getOutTradeNo());
        view.put("channel", "ORIGINAL");
        view.put("user_received_account", "支付用户零钱");
        if (r.getSuccessTime() != null) {
            view.put("success_time", rfc3339(r.getSuccessTime()));
        }
        view.put("create_time", rfc3339(r.getCreatedAt()));
        view.put("status", r.getStatus());
        view.put("funds_account", "AVAILABLE");
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", r.getTotal());
        amount.put("refund", r.getRefund());
        amount.put("payer_total", r.getTotal());
        amount.put("payer_refund", r.getRefund());
        amount.put("settlement_refund", r.getRefund());
        amount.put("settlement_total", r.getTotal());
        amount.put("discount_refund", 0);
        amount.put("currency", "CNY");
        view.put("amount", amount);
        return view;
    }

    /** 子商户登记接口的应答。 */
    public static Map<String, Object> toSubMerchantView(SubMerchantRspDTO m) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("sub_mchid", m.getSubMchid());
        view.put("name", m.getName());
        view.put("create_time", rfc3339(m.getCreatedAt()));
        return view;
    }
}
