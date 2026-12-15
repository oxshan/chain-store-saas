package com.chainstore.auth.internal.customer;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.auth.api.AuthErrorCode;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class CustomerDtosTest {

    @Test
    void phoneIsMaskedKeepingFirstThreeAndLastFour() {
        assertThat(CustomerDtos.maskPhone("13812348821")).isEqualTo("138****8821");
        assertThat(CustomerDtos.maskPhone("1234567")).isEqualTo("123****4567");
        assertThat(CustomerDtos.maskPhone("123456")).isEqualTo("****");
        assertThat(CustomerDtos.maskPhone(null)).isEqualTo("****");
    }

    @Test
    void phonePatternAcceptsMainlandMobileNumbersOnly() {
        assertThat("13800138000").matches(CustomerDtos.PHONE_REGEX);
        assertThat("19999999999").matches(CustomerDtos.PHONE_REGEX);
        assertThat("12800138000").doesNotMatch(CustomerDtos.PHONE_REGEX);
        assertThat("1380013800").doesNotMatch(CustomerDtos.PHONE_REGEX);
        assertThat("138001380000").doesNotMatch(CustomerDtos.PHONE_REGEX);
        assertThat("+8613800138000").doesNotMatch(CustomerDtos.PHONE_REGEX);
        assertThat("13800138000\n").doesNotMatch(CustomerDtos.PHONE_REGEX);
    }

    @Test
    void codeHashDependsOnSceneAndPhoneAndNeverContainsTheCode() {
        String hash = VerificationCodeService.hash(SmsScene.LOGIN, "13800138000", "246810");

        assertThat(hash).matches("[0-9a-f]{64}").doesNotContain("246810");
        assertThat(VerificationCodeService.hash(SmsScene.LOGIN, "13800138000", "246810")).isEqualTo(hash);
        assertThat(VerificationCodeService.hash(SmsScene.LOGIN, "13800138001", "246810")).isNotEqualTo(hash);
        assertThat(VerificationCodeService.hash(SmsScene.LOGIN, "13800138000", "246811")).isNotEqualTo(hash);
    }

    @Test
    void smsCodeRulesDefaultToThePrdValues() {
        SmsCodeProperties defaults = new SmsCodeProperties(null, null, null, null, null);

        assertThat(defaults.ttl()).hasMinutes(5);
        assertThat(defaults.cooldown()).hasSeconds(60);
        assertThat(defaults.dailyLimit()).isEqualTo(10);
        assertThat(defaults.ipHourlyLimit()).isEqualTo(50);
        assertThat(defaults.maxAttempts()).isEqualTo(5);
    }

    @Test
    void errorCodesAreSixDigitsInModule12AndUnique() {
        assertThat(Arrays.stream(AuthErrorCode.values()).map(AuthErrorCode::code))
                .doesNotHaveDuplicates()
                .allMatch(code -> code >= 120000 && code <= 129999);
        assertThat(Arrays.stream(AuthErrorCode.values())).allMatch(code -> code.httpStatus() == 200);
    }
}
