package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.api.TrackMonitorStatus;
import com.chainstore.fulfillment.api.TrackPush;
import com.chainstore.fulfillment.config.Kuaidi100Properties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 快递 100 推送回调的验签与解析。只做解析，不写业务表。
 *
 * <p>推送是 POST 表单：{@code param}（JSON：监控状态 status、message、全量结果 lastResult）和
 * {@code sign} = MD5(param + salt) 转大写，salt 是订阅时提交的随机串。
 * 回调接口处理完后要返回 {@link #SUCCESS_RESPONSE}，否则物流服务会重试。
 */
@Component
@EnableConfigurationProperties(Kuaidi100Properties.class)
public class Kuaidi100PushParser {

    /** 回调处理成功时返回给物流服务的响应体。 */
    public static final String SUCCESS_RESPONSE = "{\"result\":true,\"returnCode\":\"200\",\"message\":\"成功\"}";
    /** 回调处理失败时的响应体（物流服务会重试）。 */
    public static final String FAILURE_RESPONSE = "{\"result\":false,\"returnCode\":\"500\",\"message\":\"服务器错误\"}";

    private final String salt;
    private final JsonMapper json;

    public Kuaidi100PushParser(Kuaidi100Properties properties, JsonMapper json) {
        this.salt = properties.callbackSalt();
        this.json = json;
    }

    /**
     * 验签并解析一次推送。
     *
     * @param param 表单里的 param 原文（签名是对原文算的，不能先解析再序列化）
     * @param sign  表单里的 sign；没有带时传 null
     * @return 签名不对（含没带签名、param 为空）时 {@link TrackPush#signatureValid()} 为 false；不会抛异常
     */
    public TrackPush parse(String param, String sign) {
        boolean signatureValid = param != null && !param.isEmpty()
                && Kuaidi100Signer.matches(Kuaidi100Signer.pushSign(param, salt), sign);
        JsonNode root = null;
        if (param != null) {
            try {
                root = json.readTree(param);
            } catch (JacksonException e) {
                // 内容不合法：按没有结果处理
            }
        }
        if (root == null || !root.isObject()) {
            return new TrackPush(signatureValid, TrackMonitorStatus.UNKNOWN, null, null);
        }
        return new TrackPush(signatureValid,
                TrackMonitorStatus.of(Kuaidi100ResultParser.text(root, "status")),
                Kuaidi100ResultParser.text(root, "message"),
                Kuaidi100ResultParser.parse(root.get("lastResult")));
    }
}
