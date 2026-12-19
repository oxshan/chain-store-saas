package com.chainstore.auth.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.auth.config.SmsCodeProperties;
import com.chainstore.auth.enums.SmsScene;
import org.junit.jupiter.api.Test;

class VerificationCodeServiceImplTest {

    @Test
    void codeHashDependsOnSceneAndPhoneAndNeverContainsTheCode() {
        String hash = VerificationCodeServiceImpl.hash(SmsScene.LOGIN, "13800138000", "246810");

        assertThat(hash).matches("[0-9a-f]{64}").doesNotContain("246810");
        assertThat(VerificationCodeServiceImpl.hash(SmsScene.LOGIN, "13800138000", "246810")).isEqualTo(hash);
        assertThat(VerificationCodeServiceImpl.hash(SmsScene.LOGIN, "13800138001", "246810")).isNotEqualTo(hash);
        assertThat(VerificationCodeServiceImpl.hash(SmsScene.LOGIN, "13800138000", "246811")).isNotEqualTo(hash);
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
}
