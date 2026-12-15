package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.config.MapProperties;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.service.AmapAuthService;
import com.chainstore.mock.map.service.AmapException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * 数字签名规则（高德官方 "数字签名获取和使用方法"）：
 * {@code sig = MD5(按参数名升序排列的 "参数名=参数值" 用 & 连接（包括 key，不包括 sig） + 私钥)}，参数值用 UTF-8 原文（不做 URL 编码）。
 * 例：参数 a=23、b=12、d=48、f=8、c=67，私钥 bbbbb → {@code md5("a=23&b=12&c=67&d=48&f=8bbbbb")}。
 */
@Service
public class AmapAuthServiceImpl implements AmapAuthService {

    private final MapProperties properties;

    public AmapAuthServiceImpl(MapProperties properties) {
        this.properties = properties;
    }

    @Override
    public void check(Map<String, List<String>> params) {
        String key = first(params, "key");
        if (key == null || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), properties.key().getBytes(StandardCharsets.UTF_8))) {
            throw new AmapException(AmapInfo.INVALID_USER_KEY);
        }
        if (!properties.signatureEnabled()) {
            return;
        }
        String sig = first(params, "sig");
        if (sig == null || !sig.equalsIgnoreCase(sign(params, properties.privateKey()))) {
            throw new AmapException(AmapInfo.INVALID_USER_SIGNATURE);
        }
    }

    /** 计算签名（小写十六进制）。同名参数出现多次时取第一个。 */
    public static String sign(Map<String, List<String>> params, String privateKey) {
        TreeMap<String, String> sorted = new TreeMap<>();
        params.forEach((name, values) -> {
            if (!"sig".equals(name) && values != null && !values.isEmpty()) {
                sorted.put(name, values.getFirst() == null ? "" : values.getFirst());
            }
        });
        StringBuilder text = new StringBuilder();
        sorted.forEach((name, value) -> text.append(text.isEmpty() ? "" : "&").append(name).append('=').append(value));
        text.append(privateKey);
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            return HexFormat.of().formatHex(md5.digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String first(Map<String, List<String>> params, String name) {
        List<String> values = params.get(name);
        return values == null || values.isEmpty() ? null : values.getFirst();
    }
}
