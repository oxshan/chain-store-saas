package com.chainstore.mock.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.mock.map.config.MapProperties;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.service.AmapException;
import com.chainstore.mock.map.service.impl.AmapAuthServiceImpl;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AmapAuthServiceTest {

    private static final String KEY = "test-key-0123456789";
    private static final String PRIVATE_KEY = "test-private-key-abcdef";

    @Test
    void signatureMatchesOfficialExample() {
        // 官方文档的例子：a=23，b=12，d=48，f=8，c=67，私钥 bbbbb → md5("a=23&b=12&c=67&d=48&f=8bbbbb")
        Map<String, List<String>> params = new LinkedHashMap<>();
        params.put("a", List.of("23"));
        params.put("b", List.of("12"));
        params.put("d", List.of("48"));
        params.put("f", List.of("8"));
        params.put("c", List.of("67"));
        assertThat(AmapAuthServiceImpl.sign(params, "bbbbb")).isEqualTo(md5Hex("a=23&b=12&c=67&d=48&f=8bbbbb"));
        // sig 自己不参与签名
        params.put("sig", List.of("whatever"));
        assertThat(AmapAuthServiceImpl.sign(params, "bbbbb")).isEqualTo(md5Hex("a=23&b=12&c=67&d=48&f=8bbbbb"));
    }

    @Test
    void signatureUsesRawUtf8Values() {
        Map<String, List<String>> params = Map.of("key", List.of(KEY), "address", List.of("上海市静安区南京西路1618号"));
        assertThat(AmapAuthServiceImpl.sign(params, PRIVATE_KEY))
                .isEqualTo(md5Hex("address=上海市静安区南京西路1618号&key=" + KEY + PRIVATE_KEY));
    }

    @Test
    void keyIsAlwaysChecked() {
        AmapAuthServiceImpl auth = new AmapAuthServiceImpl(new MapProperties(KEY, null, null, null, null));
        assertThatCode(() -> auth.check(Map.of("key", List.of(KEY), "sig", List.of("ignored")))).doesNotThrowAnyException();
        expect(() -> auth.check(Map.of("key", List.of("other"))), AmapInfo.INVALID_USER_KEY);
        expect(() -> auth.check(Map.of()), AmapInfo.INVALID_USER_KEY);
    }

    @Test
    void signatureIsRequiredWhenPrivateKeyIsConfigured() {
        AmapAuthServiceImpl auth = new AmapAuthServiceImpl(new MapProperties(KEY, PRIVATE_KEY, null, null, null));
        Map<String, List<String>> params = new LinkedHashMap<>();
        params.put("key", List.of(KEY));
        params.put("location", List.of("121.445341,31.22345"));
        String sig = AmapAuthServiceImpl.sign(params, PRIVATE_KEY);

        expect(() -> auth.check(params), AmapInfo.INVALID_USER_SIGNATURE);
        params.put("sig", List.of("0".repeat(32)));
        expect(() -> auth.check(params), AmapInfo.INVALID_USER_SIGNATURE);
        params.put("sig", List.of(sig.toUpperCase()));
        assertThatCode(() -> auth.check(params)).doesNotThrowAnyException();
        // 参数被改过
        params.put("location", List.of("121.445341,31.22346"));
        expect(() -> auth.check(params), AmapInfo.INVALID_USER_SIGNATURE);
        // 签名对但 key 不对：先报 key
        params.put("key", List.of("other"));
        expect(() -> auth.check(params), AmapInfo.INVALID_USER_KEY);
    }

    @Test
    void missingKeyConfigFailsFast() {
        assertThatThrownBy(() -> new MapProperties(" ", null, null, null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("AMAP_KEY");
    }

    private static void expect(Runnable action, AmapInfo info) {
        assertThatThrownBy(action::run).isInstanceOf(AmapException.class)
                .satisfies(e -> assertThat(((AmapException) e).info()).isEqualTo(info));
    }

    private static String md5Hex(String text) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
