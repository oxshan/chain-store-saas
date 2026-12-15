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
}
