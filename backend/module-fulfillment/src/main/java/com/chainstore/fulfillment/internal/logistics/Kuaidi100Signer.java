package com.chainstore.fulfillment.internal.logistics;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/** 快递 100 的签名：MD5 后转 32 位大写。MD5 是协议规定的算法，不是本系统的选择。 */
final class Kuaidi100Signer {

    private Kuaidi100Signer() {
    }

    /** 实时查询请求的签名：MD5(param + key + customer)。 */
    static String querySign(String param, String key, String customer) {
        return md5Upper(param + key + customer);
    }

    /** 推送回调的签名：MD5(param + salt)。 */
    static String pushSign(String param, String salt) {
        return md5Upper(param + salt);
    }

    /** 比较签名：不区分大小写（文档写的是大写，有的环境会给小写），比较耗时与内容无关。 */
    static boolean matches(String expected, String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    static String md5Upper(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
