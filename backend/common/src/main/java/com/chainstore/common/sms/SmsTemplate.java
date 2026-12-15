package com.chainstore.common.sms;

import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 短信模板。真正的内容登记在通道侧（按 {@code code} 匹配）；这里的 {@code content} 只用来生成发送日志里的脱敏内容。
 *
 * @param code            通道侧的模板码
 * @param content         模板内容，占位符 {@code ${参数名}}
 * @param sensitiveParams 敏感参数（验证码等）：写日志时替换为 {@value #MASK}，不落明文
 */
public record SmsTemplate(String code, String content, Set<String> sensitiveParams) {

    public static final String MASK = "******";

    /** 登录验证码。参数：code（验证码）、minutes（有效分钟数）。 */
    public static final SmsTemplate LOGIN_CODE = new SmsTemplate(
            "LOGIN_CODE", "您的登录验证码是 ${code}，${minutes} 分钟内有效，请勿泄露给他人。", Set.of("code"));

    /** 通用验证码（登录以外的手机号验证）。参数：code（验证码）、minutes（有效分钟数）。 */
    public static final SmsTemplate VERIFY_CODE = new SmsTemplate(
            "VERIFY_CODE", "您的验证码是 ${code}，${minutes} 分钟内有效，请勿泄露给他人。", Set.of("code"));

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_]+)}");

    public SmsTemplate {
        sensitiveParams = sensitiveParams == null ? Set.of() : Set.copyOf(sensitiveParams);
    }

    /** 渲染成日志用的内容：敏感参数打码，缺失的参数保留占位符。 */
    public String renderMasked(Map<String, String> params) {
        Matcher matcher = PLACEHOLDER.matcher(content);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = sensitiveParams.contains(name) ? MASK : params.get(name);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(value == null ? matcher.group() : value));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }
}
