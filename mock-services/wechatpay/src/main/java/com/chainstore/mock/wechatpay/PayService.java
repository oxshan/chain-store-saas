package com.chainstore.mock.wechatpay;

import com.chainstore.mock.wechatpay.ApiSupport.ApiException;
import com.chainstore.mock.wechatpay.PayStore.Order;
import com.chainstore.mock.wechatpay.PayStore.Refund;
import com.chainstore.mock.wechatpay.PayStore.SubMerchant;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * 业务规则：下单、查单、关单、收银台支付、退款。字段和错误码按微信支付 APIv3 服务商模式的官方文档。
 *
 * <p>与真实微信不同的地方（只为了本地能跑）：{@code notify_url} 允许 http 和内网地址。
 */
@Service
public class PayService {

    public static final String TRADE_TYPE_H5 = "MWEB";
    public static final String TRADE_TYPE_JSAPI = "JSAPI";

    private static final Pattern OUT_TRADE_NO = Pattern.compile("^[0-9A-Za-z_\\-|*]{6,32}$");
    private static final Pattern OUT_REFUND_NO = Pattern.compile("^[0-9A-Za-z_\\-|*@]{1,64}$");
    private static final Pattern SUB_MCHID = Pattern.compile("^[0-9A-Za-z_-]{1,32}$");
    private static final int MAX_ID_RETRIES = 5;

    private final PayStore store;
    private final NotificationService notifications;
    private final WechatPayProperties properties;
    private final WechatPayCrypto crypto;
    private final ApiSupport api;
    private final TransactionTemplate transactions;

    public PayService(PayStore store, NotificationService notifications, WechatPayProperties properties, WechatPayCrypto crypto,
            ApiSupport api, TransactionTemplate transactions) {
        this.transactions = transactions;
        this.store = store;
        this.notifications = notifications;
        this.properties = properties;
        this.crypto = crypto;
        this.api = api;
    }

    /** 收银台点「支付成功」的结果。 */
    public enum PayResult { PAID, ALREADY_PAID, CLOSED, EXPIRED, NOT_FOUND }

    // ---- 子商户（模拟专用） ----

    /**
     * 分配子商户号。{@code requested} 为空时生成一个 10 位数字的；不为空时登记这个指定的值
     * （用来给已有的占位值补登记），已登记过则原样返回。
     */
    public SubMerchant createSubMerchant(String requested, String name) {
        String merchantName = name == null || name.isBlank() ? "未命名商户" : name.trim();
        if (merchantName.length() > 64) {
            throw ApiSupport.paramError("name 长度不能超过 64");
        }
        if (requested != null && !requested.isBlank()) {
            String subMchid = requested.trim();
            if (!SUB_MCHID.matcher(subMchid).matches()) {
                throw ApiSupport.paramError("sub_mchid 只能是 1–32 位的字母、数字、下划线、中划线");
            }
            try {
                store.insertSubMerchant(subMchid, merchantName, api.now());
            } catch (DuplicateKeyException e) {
                // 已登记：幂等返回
            }
            return store.findSubMerchant(subMchid).orElseThrow();
        }
        for (int i = 0; i < MAX_ID_RETRIES; i++) {
            String subMchid = "19" + crypto.randomDigits(8);
            try {
                store.insertSubMerchant(subMchid, merchantName, api.now());
                return store.findSubMerchant(subMchid).orElseThrow();
            } catch (DuplicateKeyException e) {
                // 撞号了，换一个
            }
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SYSTEM_ERROR", "生成子商户号失败，请重试");
    }

    // ---- 下单 ----

    /** H5 / JSAPI 下单。同一商户订单号在未支付时用相同参数重复下单，返回原来的订单。 */
    public Order prepay(String tradeType, JsonNode body) {
        String spAppid = ApiSupport.requiredText(body, "sp_appid", 32);
        String spMchid = ApiSupport.requiredText(body, "sp_mchid", 32);
        String subAppid = ApiSupport.optionalText(body, "sub_appid", 32);
        String subMchid = ApiSupport.requiredText(body, "sub_mchid", 32);
        String description = ApiSupport.requiredText(body, "description", 127);
        String outTradeNo = ApiSupport.requiredText(body, "out_trade_no", 32);
        String timeExpire = ApiSupport.optionalText(body, "time_expire", 64);
        String attach = ApiSupport.optionalText(body, "attach", 128);
        String notifyUrl = ApiSupport.requiredText(body, "notify_url", 255);
        long total = ApiSupport.requiredAmount(body, "amount.total");
        String currency = ApiSupport.optionalText(body, "amount.currency", 16);
        String openid = null;
        if (TRADE_TYPE_H5.equals(tradeType)) {
            ApiSupport.requiredText(body, "scene_info.payer_client_ip", 45);
            ApiSupport.requiredText(body, "scene_info.h5_info.type", 32);
        } else {
            String spOpenid = ApiSupport.optionalText(body, "payer.sp_openid", 128);
            String subOpenid = ApiSupport.optionalText(body, "payer.sub_openid", 128);
            if (spOpenid == null && subOpenid == null) {
                throw ApiSupport.paramError("payer.sp_openid 和 payer.sub_openid 必须二选一");
            }
            openid = spOpenid != null ? spOpenid : subOpenid;
        }
        if (!properties.spMchid().equals(spMchid)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MCH_NOT_EXISTS", "商户号 " + spMchid + " 不存在");
        }
        if (!OUT_TRADE_NO.matcher(outTradeNo).matches()) {
            throw ApiSupport.paramError("out_trade_no 要求 6–32 个字符，只能是数字、大小写字母和 _-|*");
        }
        if (currency != null && !"CNY".equals(currency)) {
            throw ApiSupport.paramError("amount.currency 只支持 CNY");
        }
        validateNotifyUrl(notifyUrl);
        LocalDateTime expire = timeExpire == null ? null : ApiSupport.parseRfc3339(timeExpire, "time_expire");
        requireSubMerchant(subMchid);

        Order order = new Order(0, spMchid, spAppid, subMchid, subAppid, outTradeNo, null, "wx" + crypto.randomNonce(34),
                tradeType, "NOTPAY", description, attach, total, 0, notifyUrl, openid, expire, null, null);
        try {
            store.insertOrder(order, api.now());
        } catch (DuplicateKeyException e) {
            return reuseOrder(order);
        }
        return store.findOrder(spMchid, outTradeNo).orElseThrow();
    }

    private Order reuseOrder(Order requested) {
        Order existing = store.findOrder(requested.spMchid(), requested.outTradeNo()).orElseThrow();
        switch (existing.tradeState()) {
            case "NOTPAY" -> {
                boolean same = existing.subMchid().equals(requested.subMchid()) && existing.total() == requested.total()
                        && existing.tradeType().equals(requested.tradeType());
                if (!same) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "订单号已存在，且请求参数与上次不一致，请更换商户订单号");
                }
                return existing;
            }
            case "CLOSED" -> throw new ApiException(HttpStatus.BAD_REQUEST, "ORDER_CLOSED", "该订单已关闭，请更换商户订单号重新下单");
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "ORDERPAID", "该订单已支付");
        }
    }

    /** 收银台地址（H5 下单返回的 h5_url）。之后只允许在后面拼 redirect_url。 */
    public String cashierUrl(Order order) {
        return properties.publicUrl() + "/cashier?prepay_id=" + order.prepayId();
    }

    // ---- 查单、关单 ----

    public Order requireOrder(String spMchid, String subMchid, String outTradeNo) {
        return store.findOrder(spMchid, outTradeNo)
                // 别的子商户的订单一律按"不存在"处理
                .filter(o -> o.subMchid().equals(subMchid))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_EXIST", "订单不存在"));
    }

    public void close(String spMchid, String subMchid, String outTradeNo) {
        Order order = requireOrder(spMchid, subMchid, outTradeNo);
        if (store.markClosed(order.id(), api.now())) {
            return;
        }
        Order current = store.findOrder(spMchid, outTradeNo).orElseThrow();
        if (!"CLOSED".equals(current.tradeState())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ORDERPAID", "该订单已支付，不能关闭");
        }
    }

    // ---- 收银台 ----

    /** 收银台点「支付成功」：未支付 → 支付成功，并生成支付成功通知。重复点击只生效一次。 */
    @Transactional
    public PayResult pay(String prepayId) {
        Optional<Order> found = store.findOrderByPrepayId(prepayId);
        if (found.isEmpty()) {
            return PayResult.NOT_FOUND;
        }
        Order order = found.get();
        LocalDateTime now = api.now();
        if ("NOTPAY".equals(order.tradeState()) && order.timeExpire() != null && now.isAfter(order.timeExpire())) {
            return PayResult.EXPIRED;
        }
        String transactionId = "4200" + crypto.randomDigits(24);
        if (!store.markPaid(order.id(), transactionId, "oMOCK" + crypto.randomNonce(23), now)) {
            return "CLOSED".equals(store.findOrderByPrepayId(prepayId).orElseThrow().tradeState()) ? PayResult.CLOSED : PayResult.ALREADY_PAID;
        }
        Order paid = store.findOrderByPrepayId(prepayId).orElseThrow();
        notifications.create("TRANSACTION.SUCCESS", "transaction", "支付成功", paid.outTradeNo(), paid.subMchid(), paid.notifyUrl(),
                orderView(paid));
        return PayResult.PAID;
    }

    // ---- 退款 ----

    /** 申请退款：受理后是 PROCESSING，稍后由后台任务变成 SUCCESS 并通知。同一商户退款单号只退一笔。 */
    @Transactional
    public Refund refund(String spMchid, JsonNode body) {
        String subMchid = ApiSupport.requiredText(body, "sub_mchid", 32);
        String transactionId = ApiSupport.optionalText(body, "transaction_id", 32);
        String outTradeNo = ApiSupport.optionalText(body, "out_trade_no", 32);
        String outRefundNo = ApiSupport.requiredText(body, "out_refund_no", 64);
        String reason = ApiSupport.optionalText(body, "reason", 80);
        String notifyUrl = ApiSupport.optionalText(body, "notify_url", 256);
        long refundAmount = ApiSupport.requiredAmount(body, "amount.refund");
        long total = ApiSupport.requiredAmount(body, "amount.total");
        String currency = ApiSupport.requiredText(body, "amount.currency", 16);
        if (transactionId == null && outTradeNo == null) {
            throw ApiSupport.paramError("transaction_id 和 out_trade_no 必须二选一");
        }
        if (!OUT_REFUND_NO.matcher(outRefundNo).matches()) {
            throw ApiSupport.paramError("out_refund_no 只能是数字、大小写字母和 _-|*@，不超过 64 个字符");
        }
        if (!"CNY".equals(currency)) {
            throw ApiSupport.paramError("amount.currency 只支持 CNY");
        }
        if (notifyUrl != null) {
            validateNotifyUrl(notifyUrl);
        }
        requireSubMerchant(subMchid);
        Optional<Order> found = transactionId != null ? store.findOrderByTransactionId(spMchid, transactionId)
                : store.findOrder(spMchid, outTradeNo);
        Order order = found.filter(o -> o.subMchid().equals(subMchid)).filter(o -> o.transactionId() != null)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_EXISTS", "订单不存在或未支付"));

        Optional<Refund> existing = store.findRefund(spMchid, outRefundNo);
        if (existing.isPresent()) {
            return sameRefund(existing.get(), order, refundAmount);
        }
        if (total != order.total()) {
            throw invalidRequest("订单金额不一致：amount.total 应为 " + order.total());
        }
        if (!store.reserveRefund(order.id(), refundAmount, api.now())) {
            throw invalidRequest("退款金额超过可退金额");
        }
        Refund refund = new Refund(0, "5030" + crypto.randomDigits(25), spMchid, subMchid, outRefundNo, order.outTradeNo(),
                order.transactionId(), reason, notifyUrl, refundAmount, order.total(), "PROCESSING", null, api.now());
        try {
            store.insertRefund(refund);
        } catch (DuplicateKeyException e) {
            // 同一退款单号并发提交：这次占用的金额随事务回滚，返回"处理中，请重试"
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "FREQUENCY_LIMITED", "该笔退款正在受理中，请用原单号稍后重试");
        }
        return store.findRefund(spMchid, outRefundNo).orElseThrow();
    }

    private static Refund sameRefund(Refund existing, Order order, long refundAmount) {
        if (!existing.outTradeNo().equals(order.outTradeNo()) || existing.refund() != refundAmount) {
            throw invalidRequest("退款单号已存在，且请求参数与上次不一致");
        }
        return existing;
    }

    public Refund requireRefund(String spMchid, String subMchid, String outRefundNo) {
        return store.findRefund(spMchid, outRefundNo).filter(r -> r.subMchid().equals(subMchid))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_EXISTS", "退款单不存在"));
    }

    /** 后台任务：把到时间的"处理中"退款变成退款成功，并生成退款结果通知（申请时传了 notify_url 才有）。 */
    public int settleRefunds() {
        int settled = 0;
        for (Refund refund : store.processingRefunds(api.now().minus(properties.refundDelay()))) {
            if (Boolean.TRUE.equals(transactions.execute(status -> settle(refund)))) {
                settled++;
            }
        }
        return settled;
    }

    private boolean settle(Refund refund) {
        if (!store.markRefundSucceeded(refund.id(), api.now())) {
            return false;
        }
        Refund done = store.findRefund(refund.spMchid(), refund.outRefundNo()).orElseThrow();
        if (done.notifyUrl() != null) {
            Map<String, Object> resource = new LinkedHashMap<>();
            resource.put("sp_mchid", done.spMchid());
            resource.put("sub_mchid", done.subMchid());
            resource.put("transaction_id", done.transactionId());
            resource.put("out_trade_no", done.outTradeNo());
            resource.put("refund_id", done.refundId());
            resource.put("out_refund_no", done.outRefundNo());
            resource.put("refund_status", done.status());
            resource.put("success_time", ApiSupport.rfc3339(done.successTime()));
            resource.put("user_received_account", "支付用户零钱");
            Map<String, Object> amount = new LinkedHashMap<>();
            amount.put("total", done.total());
            amount.put("refund", done.refund());
            amount.put("payer_total", done.total());
            amount.put("payer_refund", done.refund());
            resource.put("amount", amount);
            notifications.create("REFUND.SUCCESS", "refund", "退款成功", done.outRefundNo(), done.subMchid(), done.notifyUrl(), resource);
        }
        return true;
    }

    // ---- 应答报文 ----

    /** 查单应答，也是支付成功通知里 resource 的明文。 */
    public Map<String, Object> orderView(Order o) {
        boolean paid = o.transactionId() != null;
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("sp_appid", o.spAppid());
        view.put("sp_mchid", o.spMchid());
        if (o.subAppid() != null) {
            view.put("sub_appid", o.subAppid());
        }
        view.put("sub_mchid", o.subMchid());
        view.put("out_trade_no", o.outTradeNo());
        if (paid) {
            view.put("transaction_id", o.transactionId());
        }
        view.put("trade_type", o.tradeType());
        view.put("trade_state", o.tradeState());
        view.put("trade_state_desc", switch (o.tradeState()) {
            case "SUCCESS" -> "支付成功";
            case "REFUND" -> "订单发生过退款，退款详情请查询退款单";
            case "CLOSED" -> "订单已关闭";
            default -> "订单未支付";
        });
        if (paid) {
            view.put("bank_type", "OTHERS");
        }
        if (o.attach() != null) {
            view.put("attach", o.attach());
        }
        if (paid) {
            view.put("success_time", ApiSupport.rfc3339(o.successTime()));
            Map<String, Object> payer = new LinkedHashMap<>();
            payer.put("sp_openid", o.payerOpenid());
            view.put("payer", payer);
        }
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", o.total());
        if (paid) {
            amount.put("payer_total", o.total());
        }
        amount.put("currency", "CNY");
        if (paid) {
            amount.put("payer_currency", "CNY");
        }
        view.put("amount", amount);
        return view;
    }

    /** 申请退款 / 查询退款的应答。 */
    public Map<String, Object> refundView(Refund r) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("refund_id", r.refundId());
        view.put("out_refund_no", r.outRefundNo());
        view.put("transaction_id", r.transactionId());
        view.put("out_trade_no", r.outTradeNo());
        view.put("channel", "ORIGINAL");
        view.put("user_received_account", "支付用户零钱");
        if (r.successTime() != null) {
            view.put("success_time", ApiSupport.rfc3339(r.successTime()));
        }
        view.put("create_time", ApiSupport.rfc3339(r.createdAt()));
        view.put("status", r.status());
        view.put("funds_account", "AVAILABLE");
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", r.total());
        amount.put("refund", r.refund());
        amount.put("payer_total", r.total());
        amount.put("payer_refund", r.refund());
        amount.put("settlement_refund", r.refund());
        amount.put("settlement_total", r.total());
        amount.put("discount_refund", 0);
        amount.put("currency", "CNY");
        view.put("amount", amount);
        return view;
    }

    // ---- 校验 ----

    private void requireSubMerchant(String subMchid) {
        if (store.findSubMerchant(subMchid).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MCH_NOT_EXISTS",
                    "子商户号 " + subMchid + " 不存在，请先调用 POST /mock/v1/sub-merchants 登记");
        }
    }

    /** 真实微信要求 https 公网地址；这里放宽为 http / https 的绝对地址，仍然不允许带参数。 */
    static void validateNotifyUrl(String notifyUrl) {
        URI uri;
        try {
            uri = new URI(notifyUrl);
        } catch (URISyntaxException e) {
            throw ApiSupport.paramError("notify_url 不是合法的地址");
        }
        boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
        if (!http || uri.getHost() == null || uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath())) {
            throw ApiSupport.paramError("notify_url 必须是 http(s) 开头、带路径的完整地址");
        }
        if (uri.getQuery() != null || uri.getFragment() != null) {
            throw ApiSupport.paramError("notify_url 不能携带参数");
        }
    }

    private static ApiException invalidRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }
}
