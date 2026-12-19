package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.config.WechatPayProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

/**
 * 端到端：真实的 {@link WechatPartnerChannel} 对着一个正在运行的微信支付模拟服务（{@code mock-services/wechatpay}）走完整流程——
 * 下单 → 收银台点「支付成功」→ 收到回调并验签、解密 → 查单一致 → 退款 → 退款回调 → 查退款一致 → 重发回调。
 *
 * <p>后端和模拟服务是两个独立的构建，CI 里不会同时起两边，所以这个测试只在给了环境变量时运行：
 * <pre>
 * WECHATPAY_E2E_BASE_URL=http://localhost:8091   模拟服务地址（必填，没有就跳过）
 * WECHATPAY_E2E_CALLBACK_HOST=127.0.0.1          模拟服务回调本测试时用的主机名；模拟服务在容器里时用 host.docker.internal
 * WECHATPAY_API_V3_KEY / WECHATPAY_MCH_PRIVATE_KEY / WECHATPAY_MCH_CERT / WECHATPAY_PLATFORM_CERT   与模拟服务配对的密钥
 * WECHATPAY_SP_MCHID                             可选，默认 1900000001
 * </pre>
 * 协议本身在 CI 里由两边各自的测试按同一份官方规则验证：这里的 {@link WechatPartnerChannelTest}、{@link WechatNotificationTest}
 * 和模拟服务的 {@code WechatPayApplicationTest}。
 */
@EnabledIfEnvironmentVariable(named = "WECHATPAY_E2E_BASE_URL", matches = "https?://.+")
@Timeout(120)
class WechatPartnerChannelMockE2ETest {

    private record Callback(String path, NotificationRequest request) {
    }

    private final String baseUrl = System.getenv("WECHATPAY_E2E_BASE_URL").replaceAll("/+$", "");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final BlockingQueue<Callback> callbacks = new LinkedBlockingQueue<>();
    private HttpServer receiver;
    private WechatPartnerChannel channel;

    @BeforeEach
    void setUp() throws Exception {
        channel = new WechatPartnerChannel(new WechatPayProperties(baseUrl, env("WECHATPAY_SP_MCHID", "1900000001"),
                env("WECHATPAY_SP_APPID", "wxmock0000000000"), System.getenv("WECHATPAY_API_V3_KEY"),
                System.getenv("WECHATPAY_MCH_PRIVATE_KEY"), System.getenv("WECHATPAY_MCH_CERT"),
                System.getenv("WECHATPAY_PLATFORM_CERT"), Duration.ofSeconds(5), null), JsonMapper.builder().build(), Clock.systemUTC());
        // 扮演后端的回调接口：原样取出签名头和请求体，应答 200
        receiver = HttpServer.create(new InetSocketAddress("0.0.0.0", 0), 0);
        receiver.createContext("/", exchange -> {
            callbacks.add(new Callback(exchange.getRequestURI().getPath(), new NotificationRequest(
                    exchange.getRequestHeaders().getFirst("Wechatpay-Serial"), exchange.getRequestHeaders().getFirst("Wechatpay-Timestamp"),
                    exchange.getRequestHeaders().getFirst("Wechatpay-Nonce"), exchange.getRequestHeaders().getFirst("Wechatpay-Signature"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        receiver.start();
    }

    @AfterEach
    void tearDown() {
        receiver.stop(0);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private String notifyUrl(String path) {
        return "http://" + env("WECHATPAY_E2E_CALLBACK_HOST", "127.0.0.1") + ":" + receiver.getAddress().getPort() + path;
    }

    /** 网页上的表单操作（登记子商户、收银台按钮、重发回调）。 */
    private HttpResponse<String> form(String path, String... pairs) throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            body.append(i == 0 ? "" : "&").append(pairs[i]).append('=').append(URLEncoder.encode(pairs[i + 1], StandardCharsets.UTF_8));
        }
        return http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private Callback awaitCallback() throws InterruptedException {
        Callback callback = callbacks.poll(20, TimeUnit.SECONDS);
        assertThat(callback).as("20 秒内应该收到回调").isNotNull();
        return callback;
    }

    @Test
    void payThenRefundAgainstTheRunningMock() throws Exception {
        String suffix = Long.toString(System.currentTimeMillis());
        String subMchid = "E2E-" + suffix;
        String payNo = "E2EPAY" + suffix;
        String refundNo = "E2ERF" + suffix;
        assertThat(form("/console/sub-merchants", "name", "端到端测试店", "sub_mchid", subMchid).statusCode()).isEqualTo(303);

        // 下单
        PrepayResult prepay = channel.prepay(PrepayCommand.h5(subMchid, payNo, "端到端测试商品", 2_599, notifyUrl("/pay"), "203.0.113.9", null));
        assertThat(prepay.payUrl()).contains("/cashier?prepay_id=");
        String prepayId = prepay.payUrl().substring(prepay.payUrl().indexOf("prepay_id=") + "prepay_id=".length());
        // 相同参数重复下单：同一个支付地址
        assertThat(channel.prepay(PrepayCommand.h5(subMchid, payNo, "端到端测试商品", 2_599, notifyUrl("/pay"), "203.0.113.9", null)))
                .isEqualTo(prepay);
        ChannelOrder unpaid = channel.queryOrder(subMchid, payNo);
        assertThat(unpaid.status()).isEqualTo(ChannelTradeStatus.NOT_PAID);
        assertThat(unpaid.totalAmount()).isEqualTo(2_599);
        assertThat(unpaid.channelTradeNo()).isNull();

        // 收银台点「支付失败」：订单仍未支付，没有回调
        assertThat(form("/cashier/fail", "prepay_id", prepayId).body()).contains("支付失败");
        assertThat(channel.queryOrder(subMchid, payNo).status()).isEqualTo(ChannelTradeStatus.NOT_PAID);
        assertThat(callbacks.poll(2, TimeUnit.SECONDS)).as("支付失败不应该有回调").isNull();

        // 收银台点「支付成功」→ 收到回调 → 验签、解密 → 查单一致
        assertThat(form("/cashier/pay", "prepay_id", prepayId).body()).contains("支付成功");
        Callback payCallback = awaitCallback();
        assertThat(payCallback.path()).isEqualTo("/pay");
        ChannelNotification paid = channel.parseNotification(payCallback.request());
        assertThat(paid.type()).isEqualTo(ChannelNotification.Type.PAYMENT);
        assertThat(paid.order().subMerchantId()).isEqualTo(subMchid);
        assertThat(paid.order().payNo()).isEqualTo(payNo);
        assertThat(paid.order().status()).isEqualTo(ChannelTradeStatus.PAID);
        assertThat(paid.order().totalAmount()).isEqualTo(2_599);
        assertThat(paid.order().paidAmount()).isEqualTo(2_599L);
        assertThat(paid.order().channelTradeNo()).isNotBlank();
        assertThat(paid.order().paidAt()).isNotNull();
        assertThat(channel.queryOrder(subMchid, payNo)).isEqualTo(paid.order());

        // 重发回调：内容相同，仍然能验签、解密（后端要按幂等处理）
        String consoleHtml = http.send(HttpRequest.newBuilder(URI.create(baseUrl + "/")).build(), HttpResponse.BodyHandlers.ofString()).body();
        assertThat(consoleHtml).contains(payNo);
        assertThat(form("/console/notifications/" + paid.notificationId() + "/resend").statusCode()).isEqualTo(303);
        ChannelNotification resent = channel.parseNotification(awaitCallback().request());
        assertThat(resent).isEqualTo(paid);

        // 退款：受理 → 回调 → 查退款一致；原订单仍是已支付
        ChannelRefund accepted = channel.refund(new RefundCommand(subMchid, payNo, refundNo, 599, 2_599, "端到端测试退款", notifyUrl("/refund")));
        assertThat(accepted.status()).isIn(ChannelRefundStatus.PROCESSING, ChannelRefundStatus.SUCCESS);
        assertThat(accepted.refundAmount()).isEqualTo(599);
        assertThat(accepted.channelTradeNo()).isEqualTo(paid.order().channelTradeNo());
        // 同一退款单号重复申请：只退一笔
        assertThat(channel.refund(new RefundCommand(subMchid, payNo, refundNo, 599, 2_599, "端到端测试退款", notifyUrl("/refund")))
                .channelRefundNo()).isEqualTo(accepted.channelRefundNo());
        Callback refundCallback = awaitCallback();
        assertThat(refundCallback.path()).isEqualTo("/refund");
        ChannelNotification refunded = channel.parseNotification(refundCallback.request());
        assertThat(refunded.type()).isEqualTo(ChannelNotification.Type.REFUND);
        assertThat(refunded.refund().status()).isEqualTo(ChannelRefundStatus.SUCCESS);
        assertThat(refunded.refund().refundNo()).isEqualTo(refundNo);
        assertThat(refunded.refund().channelRefundNo()).isEqualTo(accepted.channelRefundNo());
        assertThat(refunded.refund().refundAmount()).isEqualTo(599);
        assertThat(channel.queryRefund(subMchid, refundNo)).isEqualTo(refunded.refund());
        ChannelOrder afterRefund = channel.queryOrder(subMchid, payNo);
        assertThat(afterRefund.status()).isEqualTo(ChannelTradeStatus.PAID);
        assertThat(afterRefund.channelStatus()).isEqualTo("REFUND");

        // 关单：已支付的订单关不了；另开一笔未支付的可以关，关了之后查单是已关闭
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> channel.closeOrder(subMchid, payNo))
                .isInstanceOfSatisfying(com.chainstore.common.error.BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(com.chainstore.payment.api.PaymentErrorCode.CHANNEL_ORDER_PAID));
        String closeNo = "E2ECLOSE" + suffix;
        channel.prepay(PrepayCommand.h5(subMchid, closeNo, "要关闭的订单", 100, notifyUrl("/pay"), "203.0.113.9", null));
        channel.closeOrder(subMchid, closeNo);
        channel.closeOrder(subMchid, closeNo);
        assertThat(channel.queryOrder(subMchid, closeNo).status()).isEqualTo(ChannelTradeStatus.CLOSED);
        // 别的子商户查不到这笔订单
        assertThat(form("/console/sub-merchants", "name", "另一家店", "sub_mchid", subMchid + "-B").statusCode()).isEqualTo(303);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> channel.queryOrder(subMchid + "-B", payNo))
                .isInstanceOfSatisfying(com.chainstore.common.error.BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(com.chainstore.payment.api.PaymentErrorCode.CHANNEL_ORDER_NOT_FOUND));
    }
}
