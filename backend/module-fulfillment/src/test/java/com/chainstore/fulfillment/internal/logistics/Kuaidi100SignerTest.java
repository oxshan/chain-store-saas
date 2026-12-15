package com.chainstore.fulfillment.internal.logistics;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class Kuaidi100SignerTest {

    @Test
    void md5IsThirtyTwoUpperCaseHexChars() {
        // 标准 MD5 测试向量
        assertThat(Kuaidi100Signer.md5Upper("")).isEqualTo("D41D8CD98F00B204E9800998ECF8427E");
        assertThat(Kuaidi100Signer.md5Upper("abc")).isEqualTo("900150983CD24FB0D6963F7D28E17F72");
        assertThat(Kuaidi100Signer.md5Upper("message digest")).isEqualTo("F96B697D7CB7938D525A2F31AAF161D0");
        // 中文按 UTF-8 计算
        assertThat(Kuaidi100Signer.md5Upper("快递")).matches("[0-9A-F]{32}");
    }

    @Test
    void querySignIsParamThenKeyThenCustomer() {
        assertThat(Kuaidi100Signer.querySign("a", "b", "c")).isEqualTo("900150983CD24FB0D6963F7D28E17F72");
        assertThat(Kuaidi100Signer.querySign("a", "c", "b")).isNotEqualTo(Kuaidi100Signer.querySign("a", "b", "c"));
    }

    @Test
    void pushSignIsParamThenSalt() {
        assertThat(Kuaidi100Signer.pushSign("ab", "c")).isEqualTo("900150983CD24FB0D6963F7D28E17F72");
        assertThat(Kuaidi100Signer.pushSign("c", "ab")).isNotEqualTo("900150983CD24FB0D6963F7D28E17F72");
    }

    @Test
    void matchesIgnoresCaseAndSurroundingSpacesButNothingElse() {
        String expected = Kuaidi100Signer.md5Upper("abc");
        assertThat(Kuaidi100Signer.matches(expected, expected)).isTrue();
        assertThat(Kuaidi100Signer.matches(expected, expected.toLowerCase())).isTrue();
        assertThat(Kuaidi100Signer.matches(expected, " " + expected + " ")).isTrue();
        assertThat(Kuaidi100Signer.matches(expected, null)).isFalse();
        assertThat(Kuaidi100Signer.matches(expected, "")).isFalse();
        assertThat(Kuaidi100Signer.matches(expected, expected.substring(1))).isFalse();
        assertThat(Kuaidi100Signer.matches(expected, Kuaidi100Signer.md5Upper("abd"))).isFalse();
    }
}
