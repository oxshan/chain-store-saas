package com.chainstore.mock.logistics.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/** 快递 100 的签名：MD5 后转 32 位大写。 */
public final class Kuaidi100Sign {

    private Kuaidi100Sign() {
    }

    /** 实时查询：MD5(param + key + customer)。 */
    public static String query(String param, String key, String customer) {
        return md5Upper(param + key + customer);
    }

    /** 推送：MD5(param + salt)。 */
    public static String push(String param, String salt) {
        return md5Upper(param + salt);
    }

    public static boolean matches(String expected, String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    public static String md5Upper(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
