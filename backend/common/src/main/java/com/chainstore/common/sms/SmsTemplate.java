package com.chainstore.common.sms;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 短信模板。真正的内容登记在通道侧（按 {@code code} 匹配）；这里的 {@code content} 只用来生成发送日志里的脱敏内容。
 *
 * @param code            通道侧的模板码
 * @param content         模板内容，占位符 {@code ${参数名}}
 * @param sensitiveParams 敏感参数（验证码、核销码等）：写日志时替换为 {@value #MASK}，不落明文
 */
public record SmsTemplate(String code, String content, Set<String> sensitiveParams) {

    public static final String MASK = "******";

    /** 登录验证码。参数：code（验证码）、minutes（有效分钟数）。 */
    public static final SmsTemplate LOGIN_CODE = new SmsTemplate(
            "LOGIN_CODE", "您的登录验证码是 ${code}，${minutes} 分钟内有效，请勿泄露给他人。", Set.of("code"));

    /** 通用验证码（登录以外的手机号验证）。参数：code（验证码）、minutes（有效分钟数）。 */
    public static final SmsTemplate VERIFY_CODE = new SmsTemplate(
            "VERIFY_CODE", "您的验证码是 ${code}，${minutes} 分钟内有效，请勿泄露给他人。", Set.of("code"));

    /** 自提订单支付成功。参数：storeName（门店名）、pickupTime（取货时间）、pickupCode（核销码）。 */
    public static final SmsTemplate PICKUP_ORDER_PAID = new SmsTemplate(
            "PICKUP_ORDER_PAID", "您的自提订单已支付成功，请于 ${pickupTime} 前往 ${storeName} 凭核销码 ${pickupCode} 取货。",
            Set.of("pickupCode"));

    /** 自提取货前 1 小时提醒（延时消息）。参数：storeName（门店名）、pickupTime（取货时间）、pickupCode（核销码）。 */
    public static final SmsTemplate PICKUP_REMINDER = new SmsTemplate(
            "PICKUP_REMINDER", "温馨提醒：您的自提订单将于 ${pickupTime} 到期取货，请前往 ${storeName} 凭核销码 ${pickupCode} 取货。",
            Set.of("pickupCode"));

    /** 快递订单发货（每个包裹）。参数：companyName（快递公司）、waybillNo（运单号）。 */
    public static final SmsTemplate EXPRESS_SHIPPED = new SmsTemplate(
            "EXPRESS_SHIPPED", "您的订单已由 ${companyName} 发出，运单号 ${waybillNo}，请注意查收。", Set.of());

    /** 自提核销成功。参数：storeName（门店名）、verifiedTime（核销时间）。 */
    public static final SmsTemplate PICKUP_VERIFIED = new SmsTemplate(
            "PICKUP_VERIFIED", "您在 ${storeName} 的自提订单已于 ${verifiedTime} 完成取货核销，感谢您的光临。", Set.of());

    /** 退款成功。参数：amount（格式化后的金额，单位元，如 29.90）。 */
    public static final SmsTemplate REFUND_SUCCEEDED = new SmsTemplate(
            "REFUND_SUCCEEDED", "您的订单退款 ¥${amount} 已原路退回，请注意查收。", Set.of());

    private static final Map<String, SmsTemplate> BY_CODE = List.of(
                    LOGIN_CODE, VERIFY_CODE, PICKUP_ORDER_PAID, PICKUP_REMINDER,
                    EXPRESS_SHIPPED, PICKUP_VERIFIED, REFUND_SUCCEEDED)
            .stream()
            .collect(Collectors.toUnmodifiableMap(SmsTemplate::code, Function.identity()));

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_]+)}");

    public SmsTemplate {
        sensitiveParams = sensitiveParams == null ? Set.of() : Set.copyOf(sensitiveParams);
    }

    /** 按模板码查找内置短信模板。 */
    public static Optional<SmsTemplate> findByCode(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(BY_CODE.get(code));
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
