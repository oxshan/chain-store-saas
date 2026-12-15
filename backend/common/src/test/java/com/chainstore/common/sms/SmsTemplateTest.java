package com.chainstore.common.sms;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SmsTemplateTest {

    @Test
    void sensitiveParamsAreMaskedInTheLogContent() {
        String masked = SmsTemplate.LOGIN_CODE.renderMasked(Map.of("code", "246810", "minutes", "5"));

        assertThat(masked).isEqualTo("您的登录验证码是 ******，5 分钟内有效，请勿泄露给他人。").doesNotContain("246810");
    }

    @Test
    void sensitiveParamIsMaskedEvenWhenMissingAndOtherMissingParamsKeepThePlaceholder() {
        SmsTemplate template = new SmsTemplate("T", "码 ${code}，单号 ${orderNo}，${code}", Set.of("code"));

        assertThat(template.renderMasked(Map.of())).isEqualTo("码 ******，单号 ${orderNo}，******");
    }

    @Test
    void paramValuesAreInsertedLiterally() {
        SmsTemplate template = new SmsTemplate("T", "你好 ${name}", null);

        assertThat(template.renderMasked(Map.of("name", "$1 \\ ${code}"))).isEqualTo("你好 $1 \\ ${code}");
        assertThat(template.sensitiveParams()).isEmpty();
    }

    @Test
    void notificationTemplatesRenderAndMaskPickupCodeAndAreLookupableByCode() {
        assertThat(SmsTemplate.findByCode("PICKUP_ORDER_PAID")).contains(SmsTemplate.PICKUP_ORDER_PAID);
        assertThat(SmsTemplate.findByCode("PICKUP_REMINDER")).contains(SmsTemplate.PICKUP_REMINDER);
        assertThat(SmsTemplate.findByCode("EXPRESS_SHIPPED")).contains(SmsTemplate.EXPRESS_SHIPPED);
        assertThat(SmsTemplate.findByCode("PICKUP_VERIFIED")).contains(SmsTemplate.PICKUP_VERIFIED);
        assertThat(SmsTemplate.findByCode("REFUND_SUCCEEDED")).contains(SmsTemplate.REFUND_SUCCEEDED);
        assertThat(SmsTemplate.findByCode("UNKNOWN")).isEmpty();
        assertThat(SmsTemplate.findByCode(null)).isEmpty();

        String paidMasked = SmsTemplate.PICKUP_ORDER_PAID.renderMasked(
                Map.of("storeName", "静安旗舰店", "pickupTime", "2026-12-16 14:00", "pickupCode", "824190"));
        assertThat(paidMasked)
                .contains("静安旗舰店")
                .contains("2026-12-16 14:00")
                .contains(SmsTemplate.MASK)
                .doesNotContain("824190");

        String reminderMasked = SmsTemplate.PICKUP_REMINDER.renderMasked(
                Map.of("storeName", "静安旗舰店", "pickupTime", "2026-12-16 14:00", "pickupCode", "824190"));
        assertThat(reminderMasked)
                .contains("静安旗舰店")
                .contains("2026-12-16 14:00")
                .contains(SmsTemplate.MASK)
                .doesNotContain("824190");

        assertThat(SmsTemplate.EXPRESS_SHIPPED.renderMasked(Map.of("companyName", "顺丰速运", "waybillNo", "SF1234567890")))
                .contains("顺丰速运")
                .contains("SF1234567890");
        assertThat(SmsTemplate.PICKUP_VERIFIED.renderMasked(Map.of("storeName", "静安旗舰店", "verifiedTime", "2026-12-16 14:12")))
                .contains("静安旗舰店")
                .contains("2026-12-16 14:12");
        assertThat(SmsTemplate.REFUND_SUCCEEDED.renderMasked(Map.of("amount", "29.90")))
                .contains("29.90");
    }
}
