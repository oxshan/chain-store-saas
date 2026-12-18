package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PrepayCommand;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * 沿用 WechatPartnerChannelMockE2ETest 的本地模拟服务、配套测试证书与回调主机配置。
 * 暂存原始签名报文，在指定步骤交给 MockMvc，以控制回调与查单的先后顺序。
 */
@EnabledIfEnvironmentVariable(named = "WECHATPAY_E2E_BASE_URL",
        matches = "http://(localhost|127[.]0[.]0[.]1|mock-wechatpay):8091")
@TestPropertySource(properties = {"chainstore.payment.provider=wechat",
        "chainstore.payment.wechat.base-url=${WECHATPAY_E2E_BASE_URL}",
        "chainstore.payment.wechat.mock-sub-merchant=true"})
// 随机回调地址只在本类有效，结束后释放专用上下文及连接池。
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Timeout(120)
class AfterSaleRefundFlowMockE2ETest extends AfterSaleRefundFlowSupport {

    private static final String PATH = "/api/callback/v1/payments/wechat";
    private static final BlockingQueue<NotificationRequest> CALLBACKS = new LinkedBlockingQueue<>();
    private static HttpServer receiver;

    @Autowired PaymentChannel channel;

    @DynamicPropertySource
    static void receiveCallbacks(DynamicPropertyRegistry properties) throws IOException {
        receiver = HttpServer.create(new InetSocketAddress(0), 0);
        receiver.createContext(PATH, exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                CALLBACKS.add(new NotificationRequest(headers.getFirst("Wechatpay-Serial"),
                        headers.getFirst("Wechatpay-Timestamp"), headers.getFirst("Wechatpay-Nonce"),
                        headers.getFirst("Wechatpay-Signature"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                exchange.sendResponseHeaders(200, -1);
            }
        });
        receiver.start();
        properties.add("chainstore.payment.wechat.notify-url", AfterSaleRefundFlowMockE2ETest::notifyUrl);
    }

    private static String notifyUrl() {
        String host = System.getenv().getOrDefault("WECHATPAY_E2E_CALLBACK_HOST", "127.0.0.1");
        return "http://" + host + ":" + receiver.getAddress().getPort() + PATH;
    }

    @AfterAll
    static void stopReceiver() {
        if (receiver != null) {
            receiver.stop(0);
        }
    }

    @Test
    void signedNotificationAndQueryProveTheSameRefund() throws Exception {
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            assertThat(form(http, "/console/sub-merchants", "name=flow&sub_mchid=" + sub).statusCode()).isEqualTo(303);
            var prepay = channel.prepay(PrepayCommand.h5(sub, payNo, "售后测试", 100, notifyUrl(), "203.0.113.9", null));
            String id = URI.create(prepay.payUrl()).getQuery().substring("prepay_id=".length());
            assertThat(form(http, "/cashier/pay", "prepay_id=" + URLEncoder.encode(id, StandardCharsets.UTF_8))
                    .body()).contains("支付成功");
        }
        var payment = channel.parseNotification(receive()).order();
        assertThat(payment.payNo()).isEqualTo(payNo);
        assertThat(payment.status()).isEqualTo(ChannelTradeStatus.PAID);
        paid(payment.channelTradeNo());

        Request first = apply(firstItem);
        Request second = apply(secondItem);
        submit(first);
        var delayed = receive();
        var queried = channel.queryRefund(sub, first.number());
        assertThat(queried.status()).isEqualTo(ChannelRefundStatus.SUCCESS);
        assertThat(channel.parseNotification(delayed).refund()).isEqualTo(queried);
        assertThat(evidence(first)).isEmpty();
        reconcile(first);
        assertThat(evidence(first)).contains(queried.refundedAt());
        assertThat(evidence(second)).isEmpty();
        assertQuota(50, 50);

        submit(second);
        var signed = receive();
        ChannelNotification notification = channel.parseNotification(signed);
        assertThat(notification.refund().refundNo()).isEqualTo(second.number());
        callback(signed);
        assertThat(evidence(second)).contains(notification.refund().refundedAt());
        assertQuota(100, 0);

        callback(delayed);
        callback(signed);
        reconcile(second);
        assertThat(evidence(first)).contains(queried.refundedAt());
        assertThat(evidence(second)).contains(channel.queryRefund(sub, second.number()).refundedAt());
        assertQuota(100, 0);
    }

    private NotificationRequest receive() throws InterruptedException {
        NotificationRequest request = CALLBACKS.poll(20, TimeUnit.SECONDS);
        assertThat(request).as("微信模拟服务回调").isNotNull();
        return request;
    }

    private HttpResponse<String> form(HttpClient http, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(System.getenv("WECHATPAY_E2E_BASE_URL") + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
