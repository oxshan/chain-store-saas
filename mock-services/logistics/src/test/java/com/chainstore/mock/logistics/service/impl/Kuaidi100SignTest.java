package com.chainstore.mock.logistics.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class Kuaidi100SignTest {

    @Test
    void md5IsThirtyTwoUpperCaseHexChars() {
        // 标准 MD5 测试向量
        assertThat(Kuaidi100Sign.md5Upper("")).isEqualTo("D41D8CD98F00B204E9800998ECF8427E");
        assertThat(Kuaidi100Sign.md5Upper("abc")).isEqualTo("900150983CD24FB0D6963F7D28E17F72");
        assertThat(Kuaidi100Sign.md5Upper("快递")).hasSize(32).matches("[0-9A-F]{32}");
    }

    @Test
    void querySignConcatenatesParamKeyCustomerInThatOrder() {
        assertThat(Kuaidi100Sign.query("a", "b", "c")).isEqualTo(Kuaidi100Sign.md5Upper("abc"));
        assertThat(Kuaidi100Sign.query("a", "b", "c")).isNotEqualTo(Kuaidi100Sign.query("a", "c", "b"));
    }

    @Test
    void pushSignConcatenatesParamAndSalt() {
        assertThat(Kuaidi100Sign.push("ab", "c")).isEqualTo(Kuaidi100Sign.md5Upper("abc"));
    }

    @Test
    void matchesIgnoresCaseAndRejectsNullOrWrongValues() {
        String expected = Kuaidi100Sign.md5Upper("abc");
        assertThat(Kuaidi100Sign.matches(expected, expected)).isTrue();
        assertThat(Kuaidi100Sign.matches(expected, expected.toLowerCase())).isTrue();
        assertThat(Kuaidi100Sign.matches(expected, null)).isFalse();
        assertThat(Kuaidi100Sign.matches(expected, "")).isFalse();
        assertThat(Kuaidi100Sign.matches(expected, Kuaidi100Sign.md5Upper("abd"))).isFalse();
    }
}
