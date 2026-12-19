package com.chainstore.mock.wechatpay.service.impl;

import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import com.chainstore.mock.wechatpay.convert.WechatPayConvert;
import com.chainstore.mock.wechatpay.dto.CashierOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.PayOrderRspDTO;
import com.chainstore.mock.wechatpay.dto.PayRefundRspDTO;
import com.chainstore.mock.wechatpay.dto.SubMerchantRspDTO;
import com.chainstore.mock.wechatpay.enums.PayResult;
import com.chainstore.mock.wechatpay.mapper.PayOrderMapper;
import com.chainstore.mock.wechatpay.mapper.PayRefundMapper;
import com.chainstore.mock.wechatpay.mapper.SubMerchantMapper;
import com.chainstore.mock.wechatpay.model.PayOrder;
import com.chainstore.mock.wechatpay.model.PayRefund;
import com.chainstore.mock.wechatpay.model.SubMerchant;
import com.chainstore.mock.wechatpay.service.ApiException;
import com.chainstore.mock.wechatpay.service.NotificationService;
import com.chainstore.mock.wechatpay.service.PayService;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** {@link PayService} 实现。 */
@Service
public class PayServiceImpl implements PayService {

    private static final Pattern OUT_TRADE_NO = Pattern.compile("^[0-9A-Za-z_\\-|*]{6,32}$");
    private static final Pattern OUT_REFUND_NO = Pattern.compile("^[0-9A-Za-z_\\-|*@]{1,64}$");
    private static final Pattern SUB_MCHID = Pattern.compile("^[0-9A-Za-z_-]{1,32}$");
    private static final int MAX_ID_RETRIES = 5;
    private static final int REFUND_SETTLE_BATCH = 50;

    private final SubMerchantMapper subMerchantMapper;
    private final PayOrderMapper payOrderMapper;
    private final PayRefundMapper payRefundMapper;
    private final NotificationService notifications;
    private final WechatPayProperties properties;
    private final WechatPayCrypto crypto;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public PayServiceImpl(SubMerchantMapper subMerchantMapper, PayOrderMapper payOrderMapper, PayRefundMapper payRefundMapper,
            NotificationService notifications, WechatPayProperties properties, WechatPayCrypto crypto, Clock clock,
            TransactionTemplate transactions) {
        this.subMerchantMapper = subMerchantMapper;
        this.payOrderMapper = payOrderMapper;
        this.payRefundMapper = payRefundMapper;
        this.notifications = notifications;
        this.properties = properties;
        this.crypto = crypto;
        this.clock = clock;
        this.transactions = transactions;
    }

    // ---- 子商户（模拟专用） ----

    @Override
    public SubMerchantRspDTO createSubMerchant(String requested, String name) {
        String merchantName = name == null || name.isBlank() ? "未命名商户" : name.trim();
        if (merchantName.length() > 64) {
            throw ApiException.paramError("name 长度不能超过 64");
        }
        if (requested != null && !requested.isBlank()) {
            String subMchid = requested.trim();
            if (!SUB_MCHID.matcher(subMchid).matches()) {
                throw ApiException.paramError("sub_mchid 只能是 1–32 位的字母、数字、下划线、中划线");
            }
            try {
                insertSubMerchant(subMchid, merchantName, now());
            } catch (DuplicateKeyException e) {
                // 已登记：幂等返回
            }
            return WechatPayConvert.toSubMerchantRsp(Optional.ofNullable(subMerchantMapper.selectBySubMchid(subMchid)).orElseThrow());
        }
        for (int i = 0; i < MAX_ID_RETRIES; i++) {
            String subMchid = "19" + crypto.randomDigits(8);
            try {
                insertSubMerchant(subMchid, merchantName, now());
                return WechatPayConvert.toSubMerchantRsp(Optional.ofNullable(subMerchantMapper.selectBySubMchid(subMchid)).orElseThrow());
            } catch (DuplicateKeyException e) {
                // 撞号了，换一个
            }
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SYSTEM_ERROR", "生成子商户号失败，请重试");
    }

    @Override
    public Map<String, Object> createSubMerchantView(JsonNode body) {
        SubMerchantRspDTO created = createSubMerchant(WechatPayJson.optionalText(body, "sub_mchid", 32),
                WechatPayJson.optionalText(body, "name", 64));
        return WechatPayConvert.toSubMerchantView(created);
    }

    @Override
    public List<SubMerchantRspDTO> recentSubMerchants() {
        return subMerchantMapper.selectRecent(MAX_LIST_SIZE).stream()
                .map(WechatPayConvert::toSubMerchantRsp).toList();
    }

    // ---- 下单 ----

    @Override
    public Map<String, Object> prepayH5(JsonNode body) {
        PayOrder order = prepay(TRADE_TYPE_H5, body);
        return Map.of("h5_url", properties.publicUrl() + "/cashier?prepay_id=" + order.getPrepayId());
    }

    @Override
    public Map<String, Object> prepayJsapi(JsonNode body) {
        PayOrder order = prepay(TRADE_TYPE_JSAPI, body);
        return Map.of("prepay_id", order.getPrepayId());
    }

    private PayOrder prepay(String tradeType, JsonNode body) {
        String spAppid = WechatPayJson.requiredText(body, "sp_appid", 32);
        String spMchid = WechatPayJson.requiredText(body, "sp_mchid", 32);
        String subAppid = WechatPayJson.optionalText(body, "sub_appid", 32);
        String subMchid = WechatPayJson.requiredText(body, "sub_mchid", 32);
        String description = WechatPayJson.requiredText(body, "description", 127);
        String outTradeNo = WechatPayJson.requiredText(body, "out_trade_no", 32);
        String timeExpire = WechatPayJson.optionalText(body, "time_expire", 64);
        String attach = WechatPayJson.optionalText(body, "attach", 128);
        String notifyUrl = WechatPayJson.requiredText(body, "notify_url", 255);
        long total = WechatPayJson.requiredAmount(body, "amount.total");
        String currency = WechatPayJson.optionalText(body, "amount.currency", 16);
        String openid = null;
        if (TRADE_TYPE_H5.equals(tradeType)) {
            WechatPayJson.requiredText(body, "scene_info.payer_client_ip", 45);
            WechatPayJson.requiredText(body, "scene_info.h5_info.type", 32);
        } else {
            String spOpenid = WechatPayJson.optionalText(body, "payer.sp_openid", 128);
            String subOpenid = WechatPayJson.optionalText(body, "payer.sub_openid", 128);
            if (spOpenid == null && subOpenid == null) {
                throw ApiException.paramError("payer.sp_openid 和 payer.sub_openid 必须二选一");
            }
            openid = spOpenid != null ? spOpenid : subOpenid;
        }
        if (!properties.spMchid().equals(spMchid)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MCH_NOT_EXISTS", "商户号 " + spMchid + " 不存在");
        }
        if (!OUT_TRADE_NO.matcher(outTradeNo).matches()) {
            throw ApiException.paramError("out_trade_no 要求 6–32 个字符，只能是数字、大小写字母和 _-|*");
        }
        if (currency != null && !"CNY".equals(currency)) {
            throw ApiException.paramError("amount.currency 只支持 CNY");
        }
        validateNotifyUrl(notifyUrl);
        LocalDateTime expire = timeExpire == null ? null : WechatPayJson.parseRfc3339(timeExpire, "time_expire");
        requireSubMerchant(subMchid);

        LocalDateTime now = now();
        PayOrder order = new PayOrder();
        order.setSpMchid(spMchid);
        order.setSpAppid(spAppid);
        order.setSubMchid(subMchid);
        order.setSubAppid(subAppid);
        order.setOutTradeNo(outTradeNo);
        order.setPrepayId("wx" + crypto.randomNonce(34));
        order.setTradeType(tradeType);
        order.setTradeState("NOTPAY");
        order.setDescription(description);
        order.setAttach(attach);
        order.setTotal(total);
        order.setRefunded(0L);
        order.setNotifyUrl(notifyUrl);
        order.setPayerOpenid(openid);
        order.setTimeExpire(expire);
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        try {
            payOrderMapper.insert(order);
        } catch (DuplicateKeyException e) {
            return reuseOrder(order);
        }
        return Optional.ofNullable(payOrderMapper.selectBySpMchidAndOutTradeNo(spMchid, outTradeNo)).orElseThrow();
    }

    private PayOrder reuseOrder(PayOrder requested) {
        PayOrder existing = Optional.ofNullable(
                payOrderMapper.selectBySpMchidAndOutTradeNo(requested.getSpMchid(), requested.getOutTradeNo())).orElseThrow();
        switch (existing.getTradeState()) {
            case "NOTPAY" -> {
                boolean same = existing.getSubMchid().equals(requested.getSubMchid())
                        && existing.getTotal().equals(requested.getTotal())
                        && existing.getTradeType().equals(requested.getTradeType());
                if (!same) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "订单号已存在，且请求参数与上次不一致，请更换商户订单号");
                }
                return existing;
            }
            case "CLOSED" -> throw new ApiException(HttpStatus.BAD_REQUEST, "ORDER_CLOSED", "该订单已关闭，请更换商户订单号重新下单");
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "ORDERPAID", "该订单已支付");
        }
    }

    // ---- 查单、关单 ----

    @Override
    public Map<String, Object> queryOrderView(String spMchid, String subMchid, String outTradeNo) {
        requireMerchants(spMchid, subMchid);
        return WechatPayConvert.toOrderView(requireOrder(spMchid, subMchid, outTradeNo));
    }

    @Override
    public void close(String outTradeNo, JsonNode body) {
        String spMchid = WechatPayJson.requiredText(body, "sp_mchid", 32);
        String subMchid = WechatPayJson.requiredText(body, "sub_mchid", 32);
        requireMerchants(spMchid, subMchid);
        PayOrder order = requireOrder(spMchid, subMchid, outTradeNo);
        if (payOrderMapper.markClosed(order.getId(), now()) == 1) {
            return;
        }
        PayOrder current = Optional.ofNullable(payOrderMapper.selectBySpMchidAndOutTradeNo(spMchid, outTradeNo)).orElseThrow();
        if (!"CLOSED".equals(current.getTradeState())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ORDERPAID", "该订单已支付，不能关闭");
        }
    }

    // ---- 收银台 ----

    @Override
    public Optional<CashierOrderRspDTO> findCashierOrder(String prepayId) {
        if (prepayId == null) {
            return Optional.empty();
        }
        PayOrder order = payOrderMapper.selectByPrepayId(prepayId);
        if (order == null) {
            return Optional.empty();
        }
        boolean expired = order.getTimeExpire() != null && now().isAfter(order.getTimeExpire());
        SubMerchant sub = subMerchantMapper.selectBySubMchid(order.getSubMchid());
        String merchantName = sub == null ? order.getSubMchid() : sub.getName();
        return Optional.of(WechatPayConvert.toCashierOrderRsp(order, merchantName, expired));
    }

    @Override
    @Transactional
    public PayResult pay(String prepayId) {
        PayOrder order = payOrderMapper.selectByPrepayId(prepayId);
        if (order == null) {
            return PayResult.NOT_FOUND;
        }
        LocalDateTime now = now();
        if ("NOTPAY".equals(order.getTradeState()) && order.getTimeExpire() != null && now.isAfter(order.getTimeExpire())) {
            return PayResult.EXPIRED;
        }
        String transactionId = "4200" + crypto.randomDigits(24);
        if (payOrderMapper.markPaid(order.getId(), transactionId, "oMOCK" + crypto.randomNonce(23), now) != 1) {
            PayOrder latest = Optional.ofNullable(payOrderMapper.selectByPrepayId(prepayId)).orElseThrow();
            return "CLOSED".equals(latest.getTradeState()) ? PayResult.CLOSED : PayResult.ALREADY_PAID;
        }
        PayOrder paid = Optional.ofNullable(payOrderMapper.selectByPrepayId(prepayId)).orElseThrow();
        notifications.create("TRANSACTION.SUCCESS", "transaction", "支付成功", paid.getOutTradeNo(), paid.getSubMchid(),
                paid.getNotifyUrl(), WechatPayConvert.toOrderView(paid));
        return PayResult.PAID;
    }

    // ---- 退款 ----

    @Override
    @Transactional
    public Map<String, Object> refund(String spMchid, JsonNode body) {
        String subMchid = WechatPayJson.requiredText(body, "sub_mchid", 32);
        String transactionId = WechatPayJson.optionalText(body, "transaction_id", 32);
        String outTradeNo = WechatPayJson.optionalText(body, "out_trade_no", 32);
        String outRefundNo = WechatPayJson.requiredText(body, "out_refund_no", 64);
        String reason = WechatPayJson.optionalText(body, "reason", 80);
        String notifyUrl = WechatPayJson.optionalText(body, "notify_url", 256);
        long refundAmount = WechatPayJson.requiredAmount(body, "amount.refund");
        long total = WechatPayJson.requiredAmount(body, "amount.total");
        String currency = WechatPayJson.requiredText(body, "amount.currency", 16);
        if (transactionId == null && outTradeNo == null) {
            throw ApiException.paramError("transaction_id 和 out_trade_no 必须二选一");
        }
        if (!OUT_REFUND_NO.matcher(outRefundNo).matches()) {
            throw ApiException.paramError("out_refund_no 只能是数字、大小写字母和 _-|*@，不超过 64 个字符");
        }
        if (!"CNY".equals(currency)) {
            throw ApiException.paramError("amount.currency 只支持 CNY");
        }
        if (notifyUrl != null) {
            validateNotifyUrl(notifyUrl);
        }
        requireSubMerchant(subMchid);
        PayOrder found = transactionId != null
                ? payOrderMapper.selectBySpMchidAndTransactionId(spMchid, transactionId)
                : payOrderMapper.selectBySpMchidAndOutTradeNo(spMchid, outTradeNo);
        PayOrder order = Optional.ofNullable(found)
                .filter(o -> o.getSubMchid().equals(subMchid))
                .filter(o -> o.getTransactionId() != null)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_EXISTS", "订单不存在或未支付"));

        PayRefund existing = payRefundMapper.selectBySpMchidAndOutRefundNo(spMchid, outRefundNo);
        if (existing != null) {
            return WechatPayConvert.toRefundView(sameRefund(existing, order, refundAmount));
        }
        if (total != order.getTotal()) {
            throw ApiException.invalidRequest("订单金额不一致：amount.total 应为 " + order.getTotal());
        }
        if (payOrderMapper.reserveRefund(order.getId(), refundAmount, now()) != 1) {
            throw ApiException.invalidRequest("退款金额超过可退金额");
        }
        PayRefund refund = new PayRefund();
        refund.setRefundId("5030" + crypto.randomDigits(25));
        refund.setSpMchid(spMchid);
        refund.setSubMchid(subMchid);
        refund.setOutRefundNo(outRefundNo);
        refund.setOutTradeNo(order.getOutTradeNo());
        refund.setTransactionId(order.getTransactionId());
        refund.setReason(reason);
        refund.setNotifyUrl(notifyUrl);
        refund.setRefund(refundAmount);
        refund.setTotal(order.getTotal());
        refund.setStatus("PROCESSING");
        refund.setCreatedAt(now());
        try {
            payRefundMapper.insert(refund);
        } catch (DuplicateKeyException e) {
            // 同一退款单号并发提交：这次占用的金额随事务回滚，返回"处理中，请重试"
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "FREQUENCY_LIMITED", "该笔退款正在受理中，请用原单号稍后重试");
        }
        return WechatPayConvert.toRefundView(
                Optional.ofNullable(payRefundMapper.selectBySpMchidAndOutRefundNo(spMchid, outRefundNo)).orElseThrow());
    }

    @Override
    public Map<String, Object> queryRefundView(String spMchid, String subMchid, String outRefundNo) {
        if (subMchid == null || subMchid.isBlank()) {
            throw ApiException.paramError("缺少参数 sub_mchid");
        }
        PayRefund refund = Optional.ofNullable(payRefundMapper.selectBySpMchidAndOutRefundNo(spMchid, outRefundNo))
                .filter(r -> r.getSubMchid().equals(subMchid))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_EXISTS", "退款单不存在"));
        return WechatPayConvert.toRefundView(refund);
    }

    @Override
    public int settleRefunds() {
        int settled = 0;
        for (PayRefund refund : payRefundMapper.selectProcessingBefore(now().minus(properties.refundDelay()), REFUND_SETTLE_BATCH)) {
            if (Boolean.TRUE.equals(transactions.execute(status -> settle(refund)))) {
                settled++;
            }
        }
        return settled;
    }

    @Override
    public List<PayOrderRspDTO> recentOrders() {
        return payOrderMapper.selectRecent(MAX_LIST_SIZE).stream().map(WechatPayConvert::toOrderRsp).toList();
    }

    @Override
    public List<PayRefundRspDTO> recentRefunds() {
        return payRefundMapper.selectRecent(MAX_LIST_SIZE).stream().map(WechatPayConvert::toRefundRsp).toList();
    }

    // ---- 内部辅助 ----

    private void insertSubMerchant(String subMchid, String name, LocalDateTime createdAt) {
        SubMerchant entity = new SubMerchant();
        entity.setSubMchid(subMchid);
        entity.setName(name);
        entity.setCreatedAt(createdAt);
        subMerchantMapper.insert(entity);
    }

    private PayOrder requireOrder(String spMchid, String subMchid, String outTradeNo) {
        return Optional.ofNullable(payOrderMapper.selectBySpMchidAndOutTradeNo(spMchid, outTradeNo))
                // 别的子商户的订单一律按"不存在"处理
                .filter(o -> o.getSubMchid().equals(subMchid))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_EXIST", "订单不存在"));
    }

    private void requireMerchants(String spMchid, String subMchid) {
        if (spMchid == null || spMchid.isBlank()) {
            throw ApiException.paramError("缺少参数 sp_mchid");
        }
        if (subMchid == null || subMchid.isBlank()) {
            throw ApiException.paramError("缺少参数 sub_mchid");
        }
        if (!properties.spMchid().equals(spMchid)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MCH_NOT_EXISTS", "商户号 " + spMchid + " 不存在");
        }
    }

    private void requireSubMerchant(String subMchid) {
        if (subMerchantMapper.selectBySubMchid(subMchid) == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MCH_NOT_EXISTS",
                    "子商户号 " + subMchid + " 不存在，请先调用 POST /mock/v1/sub-merchants 登记");
        }
    }

    private boolean settle(PayRefund refund) {
        if (payRefundMapper.markRefundSucceeded(refund.getId(), now()) != 1) {
            return false;
        }
        PayRefund done = Optional.ofNullable(
                payRefundMapper.selectBySpMchidAndOutRefundNo(refund.getSpMchid(), refund.getOutRefundNo())).orElseThrow();
        if (done.getNotifyUrl() != null) {
            Map<String, Object> resource = new LinkedHashMap<>();
            resource.put("sp_mchid", done.getSpMchid());
            resource.put("sub_mchid", done.getSubMchid());
            resource.put("transaction_id", done.getTransactionId());
            resource.put("out_trade_no", done.getOutTradeNo());
            resource.put("refund_id", done.getRefundId());
            resource.put("out_refund_no", done.getOutRefundNo());
            resource.put("refund_status", done.getStatus());
            resource.put("success_time", WechatPayConvert.rfc3339(done.getSuccessTime()));
            resource.put("user_received_account", "支付用户零钱");
            Map<String, Object> amount = new LinkedHashMap<>();
            amount.put("total", done.getTotal());
            amount.put("refund", done.getRefund());
            amount.put("payer_total", done.getTotal());
            amount.put("payer_refund", done.getRefund());
            resource.put("amount", amount);
            notifications.create("REFUND.SUCCESS", "refund", "退款成功", done.getOutRefundNo(), done.getSubMchid(),
                    done.getNotifyUrl(), resource);
        }
        return true;
    }

    private static PayRefund sameRefund(PayRefund existing, PayOrder order, long refundAmount) {
        if (!existing.getOutTradeNo().equals(order.getOutTradeNo()) || existing.getRefund() != refundAmount) {
            throw ApiException.invalidRequest("退款单号已存在，且请求参数与上次不一致");
        }
        return existing;
    }

    /** 真实微信要求 https 公网地址；这里放宽为 http / https 的绝对地址，仍然不允许带参数。 */
    static void validateNotifyUrl(String notifyUrl) {
        URI uri;
        try {
            uri = new URI(notifyUrl);
        } catch (URISyntaxException e) {
            throw ApiException.paramError("notify_url 不是合法的地址");
        }
        boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
        if (!http || uri.getHost() == null || uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath())) {
            throw ApiException.paramError("notify_url 必须是 http(s) 开头、带路径的完整地址");
        }
        if (uri.getQuery() != null || uri.getFragment() != null) {
            throw ApiException.paramError("notify_url 不能携带参数");
        }
    }

    private LocalDateTime now() {
        return WechatPayJson.now(clock);
    }
}
