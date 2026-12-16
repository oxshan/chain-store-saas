package com.chainstore.app.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.common.autoconfigure.CommonCoreAutoConfiguration;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.PaymentChannel;
import com.chainstore.payment.api.PrepayCommand;
import com.chainstore.payment.api.PrepayResult;
import com.chainstore.payment.api.RefundCommand;
import com.chainstore.payment.internal.wechat.PaymentChannelConfiguration;
import com.chainstore.payment.internal.wechat.SubMerchantAllocatorConfiguration;
import com.chainstore.payment.internal.wechat.WechatMockSubMerchantAllocator;
import com.chainstore.platform.api.SubMerchantAllocator;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 真实 Spring 上下文回归测试：验证加载 {@link CommonCoreAutoConfiguration}（含 {@code ApiJacksonModule}）
 * 与 {@link JacksonAutoConfiguration} 时：
 * <ul>
 *   <li>面向前端的全局 {@link JsonMapper} 仍将 {@code Long} 序列化为字符串（保持雪花 ID 精度约定）；</li>
 *   <li>{@link PaymentChannelConfiguration} 装配出的 {@link PaymentChannel} 使用独立标准 {@link JsonMapper}，
 *       调用 {@code prepay()} 与 {@code refund()} 发往微信支付渠道的出站 JSON 中，
 *       {@code amount.total} 与 {@code amount.refund} 必须是 JSON Number 而非字符串。</li>
 * </ul>
 */
@Timeout(60)
class WechatChannelSpringSerializationTest {

    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String SP_MCHID = "1900000001";
    private static final String SP_APPID = "wx8888888888888888";
    private static final String SUB_MCHID = "1912345678";
    private static final Instant NOW = Instant.parse("2026-12-16T08:30:00Z");
    private static final SelfSignedCert MERCHANT = SelfSignedCert.generate("merchant");
    private static final SelfSignedCert PLATFORM = SelfSignedCert.generate("platform");

    private record CapturedRequest(String method, String path, String body) {
    }

    private final JsonMapper rawParser = JsonMapper.builder().build();
    private final List<CapturedRequest> captured = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getRawPath();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            captured.add(new CapturedRequest(exchange.getRequestMethod(), path, reqBody));

            String respBody;
            if (path.endsWith("/transactions/h5")) {
                respBody = "{\"h5_url\":\"https://wx.tenpay.com/cgi-bin/mmpayweb-bin/checkmweb?prepay_id=wx123\"}";
            } else if (path.endsWith("/refunds")) {
                respBody = """
                        {
                          "refund_id": "5030000001",
                          "transaction_id": "4200000001",
                          "out_refund_no": "RF202612160001",
                          "out_trade_no": "PAY202612160001",
                          "status": "PROCESSING",
                          "amount": {"refund": 8800, "total": 18800, "currency": "CNY"}
                        }
                        """;
            } else if (path.endsWith("/mock/v1/sub-merchants")) {
                respBody = "{\"sub_mchid\":\"1999990001\"}";
            } else {
                respBody = "{}";
            }

            String timestamp = Long.toString(NOW.getEpochSecond());
            String nonce = "resp-nonce-" + captured.size();
            String signature = PLATFORM.sign(timestamp + "\n" + nonce + "\n" + respBody + "\n");
            exchange.getResponseHeaders().add("Wechatpay-Serial", PLATFORM.serial());
            exchange.getResponseHeaders().add("Wechatpay-Timestamp", timestamp);
            exchange.getResponseHeaders().add("Wechatpay-Nonce", nonce);
            exchange.getResponseHeaders().add("Wechatpay-Signature", signature);
            byte[] bytes = respBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private ApplicationContextRunner contextRunner() {
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        CommonCoreAutoConfiguration.class,
                        JacksonAutoConfiguration.class))
                .withUserConfiguration(
                        PaymentChannelConfiguration.class,
                        SubMerchantAllocatorConfiguration.class)
                .withBean(Clock.class, () -> Clock.fixed(NOW, ZoneOffset.UTC))
                .withPropertyValues(
                        "chainstore.payment.provider=wechat",
                        "chainstore.payment.wechat.base-url=" + baseUrl,
                        "chainstore.payment.wechat.sp-mchid=" + SP_MCHID,
                        "chainstore.payment.wechat.sp-appid=" + SP_APPID,
                        "chainstore.payment.wechat.api-v3-key=" + API_V3_KEY,
                        "chainstore.payment.wechat.merchant-private-key=" + MERCHANT.privateKeyPem(),
                        "chainstore.payment.wechat.merchant-certificate=" + MERCHANT.certificatePem(),
                        "chainstore.payment.wechat.platform-certificate=" + PLATFORM.certificatePem());
    }

    @Test
    void wechatChannelSerializesAmountsAsJsonNumbersWhileGlobalJsonMapperKeepsLongAsString() {
        contextRunner().run(context -> {
            assertThat(context).hasNotFailed();

            // 1. 确认真实 Spring 全局 JsonMapper 确实启用了 ApiJacksonModule（Long 序列化为字符串，不破坏前端雪花 ID）
            JsonMapper globalMapper = context.getBean(JsonMapper.class);
            JsonNode globalSerialized = rawParser.readTree(globalMapper.writeValueAsString(Map.of("id", 18800L)));
            assertThat(globalSerialized.get("id").isString()).isTrue();
            assertThat(globalSerialized.get("id").asString()).isEqualTo("18800");

            // 2. 实际调用装配出的 PaymentChannel.prepay()，断言出站 JSON 中 amount.total 是 JSON Number
            PaymentChannel channel = context.getBean(PaymentChannel.class);
            PrepayResult prepayResult = channel.prepay(PrepayCommand.h5(
                    SUB_MCHID,
                    "PAY202612160001",
                    "连锁门店订单",
                    18800L,
                    "https://shop.example.com/api/callback/v1/payments/wechat",
                    "127.0.0.1",
                    LocalDateTime.of(2026, 12, 16, 17, 0)));
            assertThat(prepayResult.payUrl()).isNotBlank();

            CapturedRequest prepayRequest = captured.get(0);
            assertThat(prepayRequest.path()).isEqualTo("/v3/pay/partner/transactions/h5");
            JsonNode prepayAmount = rawParser.readTree(prepayRequest.body()).get("amount");
            assertThat(prepayAmount.get("total").isIntegralNumber())
                    .as("prepay amount.total 必须为 JSON 整数而非字符串，实际请求体：%s", prepayRequest.body())
                    .isTrue();
            assertThat(prepayAmount.get("total").isString()).isFalse();
            assertThat(prepayAmount.get("total").longValue()).isEqualTo(18800L);

            // 3. 实际调用装配出的 PaymentChannel.refund()，断言出站 JSON 中 amount.refund 与 amount.total 均为 JSON Number
            ChannelRefund refundResult = channel.refund(new RefundCommand(
                    SUB_MCHID,
                    "PAY202612160001",
                    "RF202612160001",
                    8800L,
                    18800L,
                    "用户取消订单",
                    "https://shop.example.com/api/callback/v1/payments/wechat"));
            assertThat(refundResult.channelRefundNo()).isEqualTo("5030000001");

            CapturedRequest refundRequest = captured.get(1);
            assertThat(refundRequest.path()).isEqualTo("/v3/refund/domestic/refunds");
            JsonNode refundAmount = rawParser.readTree(refundRequest.body()).get("amount");
            assertThat(refundAmount.get("refund").isIntegralNumber())
                    .as("refund amount.refund 必须为 JSON 整数而非字符串，实际请求体：%s", refundRequest.body())
                    .isTrue();
            assertThat(refundAmount.get("refund").isString()).isFalse();
            assertThat(refundAmount.get("refund").longValue()).isEqualTo(8800L);
            assertThat(refundAmount.get("total").isIntegralNumber())
                    .as("refund amount.total 必须为 JSON 整数而非字符串，实际请求体：%s", refundRequest.body())
                    .isTrue();
            assertThat(refundAmount.get("total").isString()).isFalse();
            assertThat(refundAmount.get("total").longValue()).isEqualTo(18800L);

            // 4. 确认 SubMerchantAllocatorConfiguration 也正常装配并可与 mock 渠道交互
            SubMerchantAllocator allocator = context.getBean(SubMerchantAllocator.class);
            assertThat(allocator).isInstanceOf(WechatMockSubMerchantAllocator.class);
            assertThat(allocator.allocate("demo-shop")).isEqualTo("1999990001");
        });
    }

    /**
     * 纯 JDK 运行时生成临时 RSA 密钥对与自签 X.509 证书（仓库内不存放任何测试私钥，也不额外引入第三方依赖）。
     */
    private static final class SelfSignedCert {
        private static final byte[] OID_SHA256_WITH_RSA = {
            0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B
        };
        private static final byte[] OID_COMMON_NAME = {0x06, 0x03, 0x55, 0x04, 0x03};
        private static final byte[] DER_NULL = {0x05, 0x00};

        private final PrivateKey privateKey;
        private final X509Certificate certificate;

        private SelfSignedCert(PrivateKey privateKey, X509Certificate certificate) {
            this.privateKey = privateKey;
            this.certificate = certificate;
        }

        static SelfSignedCert generate(String commonName) {
            try {
                KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                gen.initialize(2048);
                KeyPair pair = gen.generateKeyPair();

                byte[] algId = derSequence(OID_SHA256_WITH_RSA, DER_NULL);
                byte[] serial = derInteger(new BigInteger(159, new SecureRandom()).abs().add(BigInteger.ONE));
                byte[] name = derSequence(derSet(derSequence(OID_COMMON_NAME, derUtf8String(commonName))));
                byte[] validity = derSequence(derUtcTime("250101000000Z"), derUtcTime("350101000000Z"));
                byte[] tbs = derSequence(serial, algId, name, validity, name, pair.getPublic().getEncoded());

                Signature signer = Signature.getInstance("SHA256withRSA");
                signer.initSign(pair.getPrivate());
                signer.update(tbs);
                byte[] sigBytes = signer.sign();

                byte[] certDer = derSequence(tbs, algId, derBitString(sigBytes));
                X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(certDer));
                return new SelfSignedCert(pair.getPrivate(), cert);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        String privateKeyPem() {
            return pem("PRIVATE KEY", privateKey.getEncoded());
        }

        String certificatePem() {
            try {
                return pem("CERTIFICATE", certificate.getEncoded());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        String serial() {
            return certificate.getSerialNumber().toString(16).toUpperCase();
        }

        String sign(String message) {
            try {
                Signature signer = Signature.getInstance("SHA256withRSA");
                signer.initSign(privateKey);
                signer.update(message.getBytes(StandardCharsets.UTF_8));
                return Base64.getEncoder().encodeToString(signer.sign());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private static String pem(String type, byte[] der) {
            return "-----BEGIN " + type + "-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8)).encodeToString(der)
                    + "\n-----END " + type + "-----\n";
        }

        private static byte[] derSequence(byte[]... items) {
            return derTag(0x30, concat(items));
        }

        private static byte[] derSet(byte[]... items) {
            return derTag(0x31, concat(items));
        }

        private static byte[] derInteger(BigInteger value) {
            return derTag(0x02, value.toByteArray());
        }

        private static byte[] derBitString(byte[] bytes) {
            byte[] content = new byte[bytes.length + 1];
            content[0] = 0x00;
            System.arraycopy(bytes, 0, content, 1, bytes.length);
            return derTag(0x03, content);
        }

        private static byte[] derUtf8String(String s) {
            return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
        }

        private static byte[] derUtcTime(String utc) {
            return derTag(0x17, utc.getBytes(StandardCharsets.US_ASCII));
        }

        private static byte[] derTag(int tag, byte[] content) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(tag);
            int len = content.length;
            if (len < 128) {
                out.write(len);
            } else if (len < 256) {
                out.write(0x81);
                out.write(len);
            } else {
                out.write(0x82);
                out.write((len >> 8) & 0xFF);
                out.write(len & 0xFF);
            }
            out.writeBytes(content);
            return out.toByteArray();
        }

        private static byte[] concat(byte[]... arrays) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (byte[] a : arrays) {
                out.writeBytes(a);
            }
            return out.toByteArray();
        }
    }
}
