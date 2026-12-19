package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.PayScene;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.config.WechatPayProperties;
import com.chainstore.payment.support.TestKeys;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 用一个本地 HTTP 服务扮演微信支付：按官方规则验请求签名、用平台私钥给应答签名。
 * 验证请求的路径、字段、签名，以及各种应答（成功、业务错误、伪造应答、连不上）的处理。
 */
@Timeout(60)
class WechatPartnerChannelTest {

    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String SP_MCHID = "1900000001";
    private static final String SP_APPID = "wx8888888888888888";
    private static final String SUB_MCHID = "1912345678";
    private static final Instant NOW = Instant.parse("2026-12-15T08:30:00Z");
    private static final TestKeys MERCHANT = TestKeys.generate("merchant");
    private static final TestKeys PLATFORM = TestKeys.generate("platform");
    private static final Pattern AUTH_FIELD = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    private record Received(String method, String url, String authorization, Map<String, String> auth, String body) {
    }

    private final JsonMapper json = JsonMapper.builder().build();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private volatile int responseStatus = 200;
    private volatile String responseBody = "{}";
    /** 应答用哪把私钥签名、签名里的时间戳、是否在签名后改动报文。 */
    private volatile TestKeys responseSigner = PLATFORM;
    private volatile String responseSerial = PLATFORM.serial();
    private volatile long responseTimestamp = NOW.getEpochSecond();
    private volatile boolean signResponse = true;
    private volatile String tamperedBody;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            Map<String, String> auth = new HashMap<>();
            Matcher matcher = AUTH_FIELD.matcher(authorization == null ? "" : authorization);
            while (matcher.find()) {
                auth.put(matcher.group(1), matcher.group(2));
            }
            received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath()
                    + (exchange.getRequestURI().getRawQuery() == null ? "" : "?" + exchange.getRequestURI().getRawQuery()),
                    authorization, auth, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            String body = responseStatus == 204 ? "" : responseBody;
            if (signResponse) {
                String nonce = "resp-nonce-" + received.size();
                exchange.getResponseHeaders().add("Wechatpay-Serial", responseSerial);
                exchange.getResponseHeaders().add("Wechatpay-Timestamp", Long.toString(responseTimestamp));
                exchange.getResponseHeaders().add("Wechatpay-Nonce", nonce);
                exchange.getResponseHeaders().add("Wechatpay-Signature", responseSigner.sign(responseTimestamp + "\n" + nonce + "\n" + body + "\n"));
            }
            byte[] bytes = (tamperedBody != null ? tamperedBody : body).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private WechatPayProperties properties(String baseUrl) {
        return new WechatPayProperties(baseUrl, SP_MCHID, SP_APPID, API_V3_KEY, MERCHANT.privateKeyPem(), MERCHANT.certificatePem(),
                PLATFORM.certificatePem(), Duration.ofSeconds(3), null);
    }

    private WechatPartnerChannel channel() {
        return new WechatPartnerChannel(properties("http://127.0.0.1:" + server.getAddress().getPort() + "/"), json,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Received last() {
        return received.get(received.size() - 1);
    }

    /** 请求签名必须符合官方规则：方法\nURL\n时间戳\n随机串\n报文主体\n，商户私钥签名。 */
    private void assertSignedByMerchant(Received request) {
        assertThat(request.authorization()).startsWith("WECHATPAY2-SHA256-RSA2048 ");
        assertThat(request.auth()).containsEntry("mchid", SP_MCHID).containsEntry("serial_no", MERCHANT.serial())
                .containsEntry("timestamp", Long.toString(NOW.getEpochSecond()));
        assertThat(request.auth().get("nonce_str")).hasSize(32);
        String message = request.method() + "\n" + request.url() + "\n" + request.auth().get("timestamp") + "\n"
                + request.auth().get("nonce_str") + "\n" + request.body() + "\n";
        assertThat(MERCHANT.verify(message, request.auth().get("signature"))).as("请求签名").isTrue();
    }

    private static void assertBiz(ThrowingCallable call, PaymentErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static String paidOrderJson() {
        return "{\"sp_appid\":\"" + SP_APPID + "\",\"sp_mchid\":\"" + SP_MCHID + "\",\"sub_mchid\":\"" + SUB_MCHID + "\","
                + "\"out_trade_no\":\"PAY1001\",\"transaction_id\":\"4200000000000000000000000001\",\"trade_type\":\"MWEB\","
                + "\"trade_state\":\"SUCCESS\",\"trade_state_desc\":\"支付成功\",\"bank_type\":\"OTHERS\",\"attach\":\"a=1\","
                + "\"success_time\":\"2026-12-15T16:29:58+08:00\",\"payer\":{\"sp_openid\":\"o1\"},"
                + "\"amount\":{\"total\":12345,\"payer_total\":12345,\"currency\":\"CNY\",\"payer_currency\":\"CNY\"}}";
    }

    private static String refundJson(String status, boolean withSuccessTime) {
        return "{\"refund_id\":\"50300000000000000000000000001\",\"out_refund_no\":\"RF1001\","
                + "\"transaction_id\":\"4200000000000000000000000001\",\"out_trade_no\":\"PAY1001\",\"channel\":\"ORIGINAL\","
                + "\"user_received_account\":\"支付用户零钱\","
                + (withSuccessTime ? "\"success_time\":\"2026-12-15T16:30:05+08:00\"," : "")
                + "\"create_time\":\"2026-12-15T16:30:00+08:00\",\"status\":\"" + status + "\",\"funds_account\":\"AVAILABLE\","
                + "\"amount\":{\"total\":12345,\"refund\":300,\"payer_total\":12345,\"payer_refund\":300,\"currency\":\"CNY\"}}";
    }

    // ---- 下单 ----

    @Test
    void h5PrepaySendsTheOfficialFieldsSignedAndReturnsThePayUrl() {
        responseBody = "{\"h5_url\":\"https://wx.tenpay.com/cgi-bin/mmpayweb-bin/checkmweb?prepay_id=wx1&package=2\"}";

        PrepayResult result = channel().prepay(new PrepayCommand(SUB_MCHID, "PAY1001", "橙子 5 斤", 12_345,
                "https://shop.example.com/api/callback/v1/wechat/pay", PayScene.H5, "203.0.113.9", null,
                LocalDateTime.of(2026, 12, 15, 17, 0, 30), "a=1"));

        assertThat(result.payUrl()).isEqualTo("https://wx.tenpay.com/cgi-bin/mmpayweb-bin/checkmweb?prepay_id=wx1&package=2");
        assertThat(result.prepayId()).isNull();
        Received request = last();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.url()).isEqualTo("/v3/pay/partner/transactions/h5");
        assertSignedByMerchant(request);
        JsonNode body = json.readTree(request.body());
        assertThat(body.get("sp_appid").asString()).isEqualTo(SP_APPID);
        assertThat(body.get("sp_mchid").asString()).isEqualTo(SP_MCHID);
        assertThat(body.get("sub_mchid").asString()).isEqualTo(SUB_MCHID);
        assertThat(body.get("description").asString()).isEqualTo("橙子 5 斤");
        assertThat(body.get("out_trade_no").asString()).isEqualTo("PAY1001");
        assertThat(body.get("time_expire").asString()).isEqualTo("2026-12-15T17:00:30+08:00");
        assertThat(body.get("attach").asString()).isEqualTo("a=1");
        assertThat(body.get("notify_url").asString()).isEqualTo("https://shop.example.com/api/callback/v1/wechat/pay");
        assertThat(body.get("amount").get("total").isIntegralNumber()).isTrue();
        assertThat(body.get("amount").get("total").asLong()).isEqualTo(12_345);
        assertThat(body.get("amount").get("currency").asString()).isEqualTo("CNY");
        assertThat(body.get("scene_info").get("payer_client_ip").asString()).isEqualTo("203.0.113.9");
        assertThat(body.get("scene_info").get("h5_info").get("type").asString()).isEqualTo("Wap");
        assertThat(body.has("payer")).isFalse();
    }

    @Test
    void jsapiPrepaySendsTheOpenidAndReturnsThePrepayId() {
        responseBody = "{\"prepay_id\":\"wx201410272009395522657a690389285100\"}";

        PrepayResult result = channel().prepay(new PrepayCommand(SUB_MCHID, "PAY1002", "橙子", 1, "https://shop.example.com/cb",
                PayScene.JSAPI, null, "oUpF8uMuAJO_M2pxb1Q9zNjWeS6o", null, null));

        assertThat(result.prepayId()).isEqualTo("wx201410272009395522657a690389285100");
        assertThat(result.payUrl()).isNull();
        assertThat(last().url()).isEqualTo("/v3/pay/partner/transactions/jsapi");
        assertSignedByMerchant(last());
        JsonNode body = json.readTree(last().body());
        assertThat(body.get("payer").get("sp_openid").asString()).isEqualTo("oUpF8uMuAJO_M2pxb1Q9zNjWeS6o");
        assertThat(body.has("scene_info")).isFalse();
        assertThat(body.has("time_expire")).isFalse();
        assertThat(body.has("attach")).isFalse();
    }

    @Test
    void prepayRejectsIncompleteCommandsBeforeCallingTheChannel() {
        WechatPartnerChannel channel = channel();

        assertThatThrownBy(() -> channel.prepay(PrepayCommand.h5(SUB_MCHID, "PAY1", "d", 0, "https://x/cb", "1.1.1.1", null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("totalAmount");
        assertThatThrownBy(() -> channel.prepay(PrepayCommand.h5(SUB_MCHID, "PAY1", "d", -1, "https://x/cb", "1.1.1.1", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> channel.prepay(PrepayCommand.h5(" ", "PAY1", "d", 1, "https://x/cb", "1.1.1.1", null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("subMerchantId");
        assertThatThrownBy(() -> channel.prepay(PrepayCommand.h5(SUB_MCHID, "PAY1", "d", 1, "https://x/cb", null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("payerClientIp");
        assertThatThrownBy(() -> channel.prepay(new PrepayCommand(SUB_MCHID, "PAY1", "d", 1, "https://x/cb", PayScene.JSAPI, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("payerOpenId");
        assertThat(received).isEmpty();
    }

    // ---- 查单、关单 ----

    @Test
    void queryOrderMapsAPaidOrder() {
        responseBody = paidOrderJson();

        ChannelOrder order = channel().queryOrder(SUB_MCHID, "PAY1001");

        assertThat(last().method()).isEqualTo("GET");
        assertThat(last().url()).isEqualTo("/v3/pay/partner/transactions/out-trade-no/PAY1001?sp_mchid=" + SP_MCHID + "&sub_mchid=" + SUB_MCHID);
        assertThat(last().body()).isEmpty();
        assertSignedByMerchant(last());
        assertThat(order).isEqualTo(new ChannelOrder(SUB_MCHID, "PAY1001", "4200000000000000000000000001", ChannelTradeStatus.PAID,
                "SUCCESS", 12_345, 12_345L, LocalDateTime.of(2026, 12, 15, 16, 29, 58), "a=1"));
    }

    @Test
    void queryOrderMapsEveryTradeState() {
        String unpaid = "{\"sp_appid\":\"a\",\"sp_mchid\":\"m\",\"sub_mchid\":\"" + SUB_MCHID + "\",\"out_trade_no\":\"PAY1001\","
                + "\"trade_state\":\"NOTPAY\",\"trade_state_desc\":\"订单未支付\",\"amount\":{\"total\":500,\"currency\":\"CNY\"}}";
        responseBody = unpaid;
        assertThat(channel().queryOrder(SUB_MCHID, "PAY1001")).isEqualTo(
                new ChannelOrder(SUB_MCHID, "PAY1001", null, ChannelTradeStatus.NOT_PAID, "NOTPAY", 500, null, null, null));

        responseBody = unpaid.replace("NOTPAY", "CLOSED");
        assertThat(channel().queryOrder(SUB_MCHID, "PAY1001").status()).isEqualTo(ChannelTradeStatus.CLOSED);
        responseBody = unpaid.replace("NOTPAY", "USERPAYING");
        assertThat(channel().queryOrder(SUB_MCHID, "PAY1001").status()).isEqualTo(ChannelTradeStatus.NOT_PAID);
        // 不认识的状态不能当作已支付
        responseBody = unpaid.replace("NOTPAY", "SOMETHING_NEW");
        ChannelOrder unknown = channel().queryOrder(SUB_MCHID, "PAY1001");
        assertThat(unknown.status()).isEqualTo(ChannelTradeStatus.NOT_PAID);
        assertThat(unknown.channelStatus()).isEqualTo("SOMETHING_NEW");
        // 发生过退款的订单仍然是已支付
        responseBody = paidOrderJson().replace("\"trade_state\":\"SUCCESS\"", "\"trade_state\":\"REFUND\"");
        ChannelOrder refunded = channel().queryOrder(SUB_MCHID, "PAY1001");
        assertThat(refunded.status()).isEqualTo(ChannelTradeStatus.PAID);
        assertThat(refunded.channelStatus()).isEqualTo("REFUND");
    }

    @Test
    void specialCharactersInNumbersAreUrlEncodedAndTheEncodedUrlIsSigned() {
        responseBody = paidOrderJson();

        channel().queryOrder("MOCK-orange", "PAY|10*01");

        assertThat(last().url()).isEqualTo("/v3/pay/partner/transactions/out-trade-no/PAY%7C10*01?sp_mchid=" + SP_MCHID + "&sub_mchid=MOCK-orange");
        assertSignedByMerchant(last());
    }

    @Test
    void closeOrderPostsBothMerchantIdsAndAcceptsAnEmpty204() {
        responseStatus = 204;

        channel().closeOrder(SUB_MCHID, "PAY1001");

        assertThat(last().method()).isEqualTo("POST");
        assertThat(last().url()).isEqualTo("/v3/pay/partner/transactions/out-trade-no/PAY1001/close");
        assertSignedByMerchant(last());
        JsonNode body = json.readTree(last().body());
        assertThat(body.get("sp_mchid").asString()).isEqualTo(SP_MCHID);
        assertThat(body.get("sub_mchid").asString()).isEqualTo(SUB_MCHID);
        assertThat(body.size()).isEqualTo(2);
    }

    // ---- 退款 ----

    @Test
    void refundSendsTheOfficialFieldsAndReturnsProcessing() {
        responseBody = refundJson("PROCESSING", false);

        ChannelRefund refund = channel().refund(new RefundCommand(SUB_MCHID, "PAY1001", "RF1001", 300, 12_345, "不想要了",
                "https://shop.example.com/api/callback/v1/wechat/refund"));

        assertThat(last().url()).isEqualTo("/v3/refund/domestic/refunds");
        assertSignedByMerchant(last());
        JsonNode body = json.readTree(last().body());
        assertThat(body.get("sub_mchid").asString()).isEqualTo(SUB_MCHID);
        assertThat(body.get("out_trade_no").asString()).isEqualTo("PAY1001");
        assertThat(body.get("out_refund_no").asString()).isEqualTo("RF1001");
        assertThat(body.get("reason").asString()).isEqualTo("不想要了");
        assertThat(body.get("notify_url").asString()).isEqualTo("https://shop.example.com/api/callback/v1/wechat/refund");
        assertThat(body.get("amount").get("refund").asLong()).isEqualTo(300);
        assertThat(body.get("amount").get("total").asLong()).isEqualTo(12_345);
        assertThat(body.get("amount").get("currency").asString()).isEqualTo("CNY");
        // 申请退款的报文里没有 sp_mchid（官方接口如此），服务商身份在 Authorization 里
        assertThat(body.has("sp_mchid")).isFalse();
        assertThat(refund).isEqualTo(new ChannelRefund(SUB_MCHID, "PAY1001", "RF1001", "50300000000000000000000000001",
                "4200000000000000000000000001", ChannelRefundStatus.PROCESSING, 300, 12_345, null));
    }

    @Test
    void queryRefundMapsEveryStatus() {
        responseBody = refundJson("SUCCESS", true);
        ChannelRefund refund = channel().queryRefund(SUB_MCHID, "RF@1001");

        assertThat(last().method()).isEqualTo("GET");
        assertThat(last().url()).isEqualTo("/v3/refund/domestic/refunds/RF%401001?sub_mchid=" + SUB_MCHID);
        assertSignedByMerchant(last());
        assertThat(refund.status()).isEqualTo(ChannelRefundStatus.SUCCESS);
        assertThat(refund.refundedAt()).isEqualTo(LocalDateTime.of(2026, 12, 15, 16, 30, 5));
        assertThat(refund.subMerchantId()).isEqualTo(SUB_MCHID);

        responseBody = refundJson("CLOSED", false);
        assertThat(channel().queryRefund(SUB_MCHID, "RF1001").status()).isEqualTo(ChannelRefundStatus.CLOSED);
        responseBody = refundJson("ABNORMAL", false);
        assertThat(channel().queryRefund(SUB_MCHID, "RF1001").status()).isEqualTo(ChannelRefundStatus.ABNORMAL);
        // 不认识的状态：不猜
        responseBody = refundJson("WHATEVER", false);
        assertBiz(() -> channel().queryRefund(SUB_MCHID, "RF1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    // ---- 错误处理 ----

    private void respondError(int status, String code) {
        responseStatus = status;
        responseBody = "{\"code\":\"" + code + "\",\"message\":\"内部细节 sub_mchid=" + SUB_MCHID + "\"}";
    }

    @Test
    void channelErrorCodesBecomeBusinessErrors() {
        PrepayCommand prepay = PrepayCommand.h5(SUB_MCHID, "PAY1001", "d", 1, "https://x/cb", "1.1.1.1", null);
        RefundCommand refund = new RefundCommand(SUB_MCHID, "PAY1001", "RF1001", 1, 1, null, "https://x/cb");

        respondError(404, "ORDER_NOT_EXIST");
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND);
        assertBiz(() -> channel().closeOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND);
        respondError(400, "ORDERPAID");
        assertBiz(() -> channel().prepay(prepay), PaymentErrorCode.CHANNEL_ORDER_PAID);
        assertBiz(() -> channel().closeOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_ORDER_PAID);
        respondError(400, "ORDER_CLOSED");
        assertBiz(() -> channel().prepay(prepay), PaymentErrorCode.CHANNEL_ORDER_CLOSED);
        // 同一个 RESOURCE_NOT_EXISTS：申请退款时是订单不存在，查询退款时是退款单不存在
        respondError(404, "RESOURCE_NOT_EXISTS");
        assertBiz(() -> channel().refund(refund), PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND);
        assertBiz(() -> channel().queryRefund(SUB_MCHID, "RF1001"), PaymentErrorCode.CHANNEL_REFUND_NOT_FOUND);
        // 参数 / 业务规则被拒
        respondError(400, "INVALID_REQUEST");
        assertBiz(() -> channel().refund(refund), PaymentErrorCode.CHANNEL_REQUEST_REJECTED);
        respondError(400, "MCH_NOT_EXISTS");
        assertBiz(() -> channel().prepay(prepay), PaymentErrorCode.CHANNEL_REQUEST_REJECTED);
        // 签名错误（配置问题）、限流、渠道故障：稍后重试
        respondError(401, "SIGN_ERROR");
        assertBiz(() -> channel().prepay(prepay), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        respondError(429, "FREQUENCY_LIMITED");
        assertBiz(() -> channel().refund(refund), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        respondError(500, "SYSTEM_ERROR");
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseStatus = 502;
        responseBody = "<html>Bad Gateway</html>";
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void channelDetailsNeverReachTheUserFacingMessage() {
        respondError(400, "INVALID_REQUEST");

        assertThatThrownBy(() -> channel().queryOrder(SUB_MCHID, "PAY1001")).isInstanceOf(BizException.class)
                .hasMessage("支付渠道未受理该请求")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(SUB_MCHID).doesNotContain("内部细节"));
    }

    @Test
    void forgedOrStaleResponsesAreNotTrusted() {
        responseBody = paidOrderJson();

        // 没有签名头
        signResponse = false;
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        signResponse = true;
        // 用别的私钥签的（即使序列号冒充平台证书）
        responseSigner = MERCHANT;
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseSigner = PLATFORM;
        // 序列号不是我们持有的平台证书
        responseSerial = "ABCDEF0123456789";
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseSerial = PLATFORM.serial();
        // 签名后报文被改：未支付改成已支付
        tamperedBody = paidOrderJson().replace("\"total\":12345", "\"total\":1");
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        tamperedBody = null;
        // 重放 5 分钟以前的应答
        responseTimestamp = NOW.getEpochSecond() - 301;
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseTimestamp = NOW.getEpochSecond() + 301;
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        // 时间窗边界内可以通过
        responseTimestamp = NOW.getEpochSecond() - 299;
        assertThat(channel().queryOrder(SUB_MCHID, "PAY1001").status()).isEqualTo(ChannelTradeStatus.PAID);
    }

    @Test
    void incompleteResponsesAreNotGuessed() {
        responseBody = "{}";
        assertBiz(() -> channel().prepay(PrepayCommand.h5(SUB_MCHID, "PAY1001", "d", 1, "https://x/cb", "1.1.1.1", null)),
                PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseBody = "not json";
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        // 说是已支付却没有微信支付订单号、金额是小数
        responseBody = paidOrderJson().replace("\"transaction_id\":\"4200000000000000000000000001\",", "");
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
        responseBody = paidOrderJson().replace("\"total\":12345", "\"total\":123.45");
        assertBiz(() -> channel().queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void unreachableChannelBecomesChannelUnavailable() {
        WechatPartnerChannel channel = channel();
        server.stop(0);

        assertBiz(() -> channel.queryOrder(SUB_MCHID, "PAY1001"), PaymentErrorCode.CHANNEL_UNAVAILABLE);
    }

    @Test
    void eachRequestUsesAFreshNonce() {
        responseBody = paidOrderJson();
        WechatPartnerChannel channel = channel();
        channel.queryOrder(SUB_MCHID, "PAY1001");
        channel.queryOrder(SUB_MCHID, "PAY1001");

        assertThat(received.get(0).auth().get("nonce_str")).isNotEqualTo(received.get(1).auth().get("nonce_str"));
        assertThat(received.get(0).auth().get("signature")).isNotEqualTo(received.get(1).auth().get("signature"));
    }

    // ---- 配置 ----

    @Test
    void configurationIsValidatedAtConstruction() {
        Clock clock = Clock.systemUTC();
        String key = MERCHANT.privateKeyPem();
        String cert = MERCHANT.certificatePem();
        String platform = PLATFORM.certificatePem();

        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties(" ", SP_MCHID, SP_APPID, API_V3_KEY, key, cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("base-url");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", null, SP_APPID, API_V3_KEY, key, cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("sp-mchid");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, "", API_V3_KEY, key, cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("sp-appid");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, "", key, cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_API_V3_KEY");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, "too-short", key, cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 字节");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, API_V3_KEY, null, cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_MCH_PRIVATE_KEY");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, API_V3_KEY, key, null, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_MCH_CERT");
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, API_V3_KEY, key, cert, " ", null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WECHATPAY_PLATFORM_CERT");
        // 私钥和证书不是一对
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, API_V3_KEY, PLATFORM.privateKeyPem(), cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("不是一对");
        // 解析失败时异常信息里不能带密钥内容
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, API_V3_KEY,
                "-----BEGIN PRIVATE KEY-----\nc2VjcmV0LWtleS1tYXRlcmlhbA==\n-----END PRIVATE KEY-----", cert, platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant-private-key")
                .satisfies(e -> assertThat(e.toString()).doesNotContain("c2VjcmV0"));
        assertThatThrownBy(() -> new WechatPartnerChannel(new WechatPayProperties("http://x", SP_MCHID, SP_APPID, API_V3_KEY, key, "garbage", platform, null, null), json, clock))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant-certificate");
        assertThat(properties("http://x").toString()).doesNotContain(API_V3_KEY).doesNotContain("PRIVATE KEY");
    }

    @Test
    void keysMayBeGivenAsBase64OfThePem() {
        responseBody = paidOrderJson();
        WechatPayProperties base64 = new WechatPayProperties("http://127.0.0.1:" + server.getAddress().getPort(), SP_MCHID, SP_APPID, API_V3_KEY,
                Base64.getEncoder().encodeToString(MERCHANT.privateKeyPem().getBytes(StandardCharsets.UTF_8)),
                Base64.getEncoder().encodeToString(MERCHANT.certificatePem().getBytes(StandardCharsets.UTF_8)),
                Base64.getEncoder().encodeToString(PLATFORM.certificatePem().getBytes(StandardCharsets.UTF_8)), null, null);

        assertThat(new WechatPartnerChannel(base64, json, Clock.fixed(NOW, ZoneOffset.UTC)).queryOrder(SUB_MCHID, "PAY1001").status())
                .isEqualTo(ChannelTradeStatus.PAID);
        assertSignedByMerchant(last());
    }
}
