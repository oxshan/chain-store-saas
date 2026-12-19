package com.chainstore.payment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.payment.api.ChannelNotification;
import com.chainstore.payment.api.ChannelOrder;
import com.chainstore.payment.api.ChannelRefund;
import com.chainstore.payment.api.ChannelRefundStatus;
import com.chainstore.payment.api.ChannelTradeStatus;
import com.chainstore.payment.api.NotificationRequest;
import com.chainstore.payment.api.PaymentErrorCode;
import com.chainstore.payment.config.WechatPayProperties;
import com.chainstore.payment.support.TestKeys;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 回调通知的验签与解密：测试扮演微信支付，用平台私钥签名、用 APIv3 密钥加密，然后逐项篡改。 */
class WechatNotificationTest {

    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-12-15T08:30:00Z");
    private static final TestKeys MERCHANT = TestKeys.generate("merchant");
    private static final TestKeys PLATFORM = TestKeys.generate("platform");
    private static final String TRANSACTION = "{\"sp_appid\":\"wx8888888888888888\",\"sp_mchid\":\"1900000001\",\"sub_mchid\":\"1912345678\","
            + "\"out_trade_no\":\"PAY1001\",\"transaction_id\":\"4200000000000000000000000001\",\"trade_type\":\"MWEB\","
            + "\"trade_state\":\"SUCCESS\",\"trade_state_desc\":\"支付成功\",\"bank_type\":\"OTHERS\",\"attach\":\"a=1\","
            + "\"success_time\":\"2026-12-15T16:29:58+08:00\",\"payer\":{\"sp_openid\":\"o1\"},"
            + "\"amount\":{\"total\":12345,\"payer_total\":12345,\"currency\":\"CNY\",\"payer_currency\":\"CNY\"}}";
    private static final String REFUND = "{\"sp_mchid\":\"1900000001\",\"sub_mchid\":\"1912345678\",\"transaction_id\":\"4200000000000000000000000001\","
            + "\"out_trade_no\":\"PAY1001\",\"refund_id\":\"50300000000000000000000000001\",\"out_refund_no\":\"RF1001\","
            + "\"refund_status\":\"SUCCESS\",\"success_time\":\"2026-12-15T16:30:05+08:00\",\"user_received_account\":\"支付用户零钱\","
            + "\"amount\":{\"total\":12345,\"refund\":300,\"payer_total\":12345,\"payer_refund\":300}}";

    private final WechatPartnerChannel channel = new WechatPartnerChannel(
            new WechatPayProperties("http://localhost:1", "1900000001", "wx8888888888888888", API_V3_KEY, MERCHANT.privateKeyPem(),
                    MERCHANT.certificatePem(), PLATFORM.certificatePem(), null, null),
            JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC));

    /** 微信支付发出的通知报文。 */
    private static String envelope(String eventType, String originalType, String plain, String key) {
        String nonce = "abcdefghijkl";
        return "{\"id\":\"EV-2018022511223320873\",\"create_time\":\"2026-12-15T16:30:00+08:00\",\"resource_type\":\"encrypt-resource\","
                + "\"event_type\":\"" + eventType + "\",\"summary\":\"摘要\",\"resource\":{\"original_type\":\"" + originalType + "\","
                + "\"algorithm\":\"AEAD_AES_256_GCM\",\"ciphertext\":\"" + TestKeys.encrypt(key, plain, nonce, originalType) + "\","
                + "\"associated_data\":\"" + originalType + "\",\"nonce\":\"" + nonce + "\"}}";
    }

    private static NotificationRequest signed(String body, long timestamp) {
        String ts = Long.toString(timestamp);
        return new NotificationRequest(PLATFORM.serial(), ts, "nonce-1", PLATFORM.sign(ts + "\nnonce-1\n" + body + "\n"), body);
    }

    private static NotificationRequest payment() {
        return signed(envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, API_V3_KEY), NOW.getEpochSecond());
    }

    private void assertInvalid(NotificationRequest request) {
        assertThatThrownBy(() -> channel.parseNotification(request))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.errorCode()).isEqualTo(PaymentErrorCode.NOTIFICATION_INVALID));
    }

    @Test
    void paymentNotificationIsVerifiedAndDecrypted() {
        ChannelNotification notification = channel.parseNotification(payment());

        assertThat(notification.notificationId()).isEqualTo("EV-2018022511223320873");
        assertThat(notification.type()).isEqualTo(ChannelNotification.Type.PAYMENT);
        assertThat(notification.refund()).isNull();
        assertThat(notification.order()).isEqualTo(new ChannelOrder("1912345678", "PAY1001", "4200000000000000000000000001",
                ChannelTradeStatus.PAID, "SUCCESS", 12_345, 12_345L, LocalDateTime.of(2026, 12, 15, 16, 29, 58), "a=1"));
    }

    @Test
    void signedRefundForAnotherServiceProviderIsRejected() {
        String foreign = REFUND.replace("1900000001", "1900000002");
        assertInvalid(signed(envelope("REFUND.SUCCESS", "refund", foreign, API_V3_KEY), NOW.getEpochSecond()));
    }

    @Test
    void refundNotificationIsVerifiedAndDecrypted() {
        ChannelNotification notification = channel.parseNotification(
                signed(envelope("REFUND.SUCCESS", "refund", REFUND, API_V3_KEY), NOW.getEpochSecond()));

        assertThat(notification.type()).isEqualTo(ChannelNotification.Type.REFUND);
        assertThat(notification.order()).isNull();
        assertThat(notification.refund()).isEqualTo(new ChannelRefund("1912345678", "PAY1001", "RF1001", "50300000000000000000000000001",
                "4200000000000000000000000001", ChannelRefundStatus.SUCCESS, 300, 12_345, LocalDateTime.of(2026, 12, 15, 16, 30, 5)));

        // 退款异常 / 关闭的通知：状态如实带出，没有成功时间
        String abnormal = REFUND.replace("\"refund_status\":\"SUCCESS\",\"success_time\":\"2026-12-15T16:30:05+08:00\"", "\"refund_status\":\"ABNORMAL\"");
        ChannelRefund refund = channel.parseNotification(signed(envelope("REFUND.ABNORMAL", "refund", abnormal, API_V3_KEY), NOW.getEpochSecond())).refund();
        assertThat(refund.status()).isEqualTo(ChannelRefundStatus.ABNORMAL);
        assertThat(refund.refundedAt()).isNull();
    }

    @Test
    void repeatedDeliveryOfTheSameNotificationParsesToTheSameResult() {
        // 微信重发时报文不变，时间戳、随机串、签名是新的
        String body = envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, API_V3_KEY);
        ChannelNotification first = channel.parseNotification(signed(body, NOW.getEpochSecond() - 20));
        ChannelNotification again = channel.parseNotification(signed(body, NOW.getEpochSecond()));

        assertThat(again).isEqualTo(first);
    }

    @Test
    void tamperedSignatureIsRejected() {
        NotificationRequest good = payment();
        char first = good.signature().charAt(0);
        String flipped = (first == 'A' ? 'B' : 'A') + good.signature().substring(1);

        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), flipped, good.body()));
        // 时间戳、随机串是签名的一部分
        assertInvalid(new NotificationRequest(good.serial(), Long.toString(NOW.getEpochSecond() + 1), good.nonce(), good.signature(), good.body()));
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), "nonce-2", good.signature(), good.body()));
        // 不是 Base64、微信的签名探测流量
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), "不是签名", good.body()));
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), "WECHATPAY/SIGNTEST/" + good.signature(), good.body()));
    }

    @Test
    void tamperedBodyIsRejected() {
        NotificationRequest good = payment();

        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), good.signature(),
                good.body().replace("TRANSACTION.SUCCESS", "REFUND.SUCCESS")));
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), good.signature(), good.body() + " "));
    }

    @Test
    void signatureFromAnyoneButThePlatformIsRejected() {
        String body = envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, API_V3_KEY);
        String ts = Long.toString(NOW.getEpochSecond());
        String forged = MERCHANT.sign(ts + "\nnonce-1\n" + body + "\n");

        // 用别的私钥签名，序列号写成平台证书的 / 写成自己的
        assertInvalid(new NotificationRequest(PLATFORM.serial(), ts, "nonce-1", forged, body));
        assertInvalid(new NotificationRequest(MERCHANT.serial(), ts, "nonce-1", forged, body));
    }

    @Test
    void tamperedCiphertextNonceOrAssociatedDataFailsDecryption() {
        String body = envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, API_V3_KEY);
        String ciphertext = body.substring(body.indexOf("\"ciphertext\":\"") + 14, body.indexOf("\",\"associated_data\""));
        byte[] raw = Base64.getDecoder().decode(ciphertext);
        raw[0] ^= 1;

        // 攻击者拿不到平台私钥；这里假设签名是对的，验证解密这一层自己也能发现篡改
        assertInvalid(signed(body.replace(ciphertext, Base64.getEncoder().encodeToString(raw)), NOW.getEpochSecond()));
        raw[0] ^= 1;
        raw[raw.length - 1] ^= 1;
        assertInvalid(signed(body.replace(ciphertext, Base64.getEncoder().encodeToString(raw)), NOW.getEpochSecond()));
        assertInvalid(signed(body.replace(ciphertext, "不是 base64"), NOW.getEpochSecond()));
        assertInvalid(signed(body.replace("\"nonce\":\"abcdefghijkl\"", "\"nonce\":\"abcdefghijkm\""), NOW.getEpochSecond()));
        assertInvalid(signed(body.replace("\"associated_data\":\"transaction\"", "\"associated_data\":\"refund\""), NOW.getEpochSecond()));
        assertInvalid(signed(body.replace("AEAD_AES_256_GCM", "AES_128_CBC"), NOW.getEpochSecond()));
    }

    @Test
    void notificationEncryptedWithAnotherApiV3KeyIsRejected() {
        assertInvalid(signed(envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, "ffffffffffffffffffffffffffffffff"), NOW.getEpochSecond()));
    }

    @Test
    void replayedNotificationOutsideTheFiveMinuteWindowIsRejected() {
        String body = envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, API_V3_KEY);

        assertInvalid(signed(body, NOW.getEpochSecond() - 301));
        assertInvalid(signed(body, NOW.getEpochSecond() + 301));
        assertThat(channel.parseNotification(signed(body, NOW.getEpochSecond() - 299)).order().payNo()).isEqualTo("PAY1001");
        assertThat(channel.parseNotification(signed(body, NOW.getEpochSecond() + 299)).order().payNo()).isEqualTo("PAY1001");
    }

    @Test
    void missingHeadersOrMalformedContentIsRejected() {
        NotificationRequest good = payment();

        assertInvalid(null);
        assertInvalid(new NotificationRequest(null, good.timestamp(), good.nonce(), good.signature(), good.body()));
        assertInvalid(new NotificationRequest(good.serial(), null, good.nonce(), good.signature(), good.body()));
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), " ", good.signature(), good.body()));
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), null, good.body()));
        assertInvalid(new NotificationRequest(good.serial(), good.timestamp(), good.nonce(), good.signature(), null));
        assertInvalid(new NotificationRequest(good.serial(), "昨天", good.nonce(), good.signature(), good.body()));
        // 签名正确但内容不对：不是 JSON、没有 resource、解密出来缺字段、不认识的通知类型
        assertInvalid(signed("not json", NOW.getEpochSecond()));
        assertInvalid(signed("{\"id\":\"1\",\"event_type\":\"TRANSACTION.SUCCESS\"}", NOW.getEpochSecond()));
        assertInvalid(signed(envelope("TRANSACTION.SUCCESS", "transaction", "{\"trade_state\":\"SUCCESS\"}", API_V3_KEY), NOW.getEpochSecond()));
        assertInvalid(signed(envelope("TRANSACTION.SUCCESS", "transaction", "plain text", API_V3_KEY), NOW.getEpochSecond()));
        assertInvalid(signed(envelope("COUPON.USE", "coupon", TRANSACTION, API_V3_KEY), NOW.getEpochSecond()));
    }

    @Test
    void bodyIsVerifiedAsUtf8Bytes() {
        // 报文里有中文（summary）：签名按 UTF-8 字节计算
        String body = envelope("TRANSACTION.SUCCESS", "transaction", TRANSACTION, API_V3_KEY);
        assertThat(body.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(body.length());

        assertThat(channel.parseNotification(signed(body, NOW.getEpochSecond())).order().status()).isEqualTo(ChannelTradeStatus.PAID);
    }
}
