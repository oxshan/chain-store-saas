package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.api.LogisticsTrackException;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.config.Kuaidi100Properties;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 快递 100 协议的客户端。第一期对接物流模拟服务（{@code mock-services/logistics}），换成真实快递 100 只改地址和凭证。
 *
 * <ul>
 *   <li>订阅：{@code POST {baseUrl}/poll}，表单 {@code schema=json}、{@code param}（JSON：company、number、key、
 *       parameters{callbackurl, salt, resultv2, phone}）；</li>
 *   <li>实时查询：{@code POST {baseUrl}/poll/query.do}，表单 {@code customer}、{@code sign} = MD5(param + key + customer) 转大写、
 *       {@code param}（JSON：com、num、phone、resultv2、order）。</li>
 * </ul>
 * 两个接口都固定传 {@code resultv2=4}：这样每条轨迹才有状态值（statusCode）和地区，也才能区分拒签（14）和普通退签（4）。
 * 出错时快递 100 也返回 HTTP 200，靠响应体里的 {@code returnCode} 区分。
 */
@Component
@EnableConfigurationProperties(Kuaidi100Properties.class)
public class Kuaidi100Tracker implements LogisticsTracker {

    /** 开通行政区域解析和高级物流状态。 */
    static final String RESULT_V2 = "4";
    private static final String CODE_OK = "200";
    /** 订阅：该运单已订阅且仍在监控中。 */
    private static final String CODE_DUPLICATE_SUBSCRIPTION = "501";
    /** 实时查询：查询无结果，请隔段时间再查。 */
    private static final String CODE_NO_RESULT = "500";

    private final Kuaidi100Properties properties;
    private final JsonMapper json;
    private final HttpClient http;
    private final URI subscribeEndpoint;
    private final URI queryEndpoint;

    public Kuaidi100Tracker(Kuaidi100Properties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
        this.subscribeEndpoint = URI.create(properties.baseUrl() + "/poll");
        this.queryEndpoint = URI.create(properties.baseUrl() + "/poll/query.do");
    }

    @Override
    public void subscribe(TrackSubscription subscription) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("callbackurl", properties.callbackUrl());
        parameters.put("salt", properties.callbackSalt());
        parameters.put("resultv2", RESULT_V2);
        if (subscription.phone() != null) {
            parameters.put("phone", subscription.phone());
        }
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("company", subscription.providerCompanyCode());
        param.put("number", subscription.waybillNo());
        param.put("key", properties.key());
        param.put("parameters", parameters);

        Map<String, String> form = new LinkedHashMap<>();
        form.put("schema", "json");
        form.put("param", json.writeValueAsString(param));
        JsonNode response = post(subscribeEndpoint, form, "订阅");

        String returnCode = Kuaidi100ResultParser.text(response, "returnCode");
        JsonNode result = response.get("result");
        boolean accepted = result != null && result.isBoolean() && result.booleanValue() && CODE_OK.equals(returnCode);
        if (!accepted && !CODE_DUPLICATE_SUBSCRIPTION.equals(returnCode)) {
            throw new LogisticsTrackException(returnCode, "物流订阅失败：returnCode=" + returnCode + "，"
                    + Kuaidi100ResultParser.text(response, "message"));
        }
    }

    @Override
    public Optional<TrackResult> query(String providerCompanyCode, String waybillNo, String phone) {
        if (providerCompanyCode == null || providerCompanyCode.isBlank() || waybillNo == null || waybillNo.isBlank()) {
            throw new IllegalArgumentException("公司编码和运单号不能为空");
        }
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("com", providerCompanyCode.trim());
        param.put("num", waybillNo.trim());
        param.put("phone", phone == null ? "" : phone.trim());
        param.put("resultv2", RESULT_V2);
        param.put("order", "desc");
        String paramJson = json.writeValueAsString(param);

        Map<String, String> form = new LinkedHashMap<>();
        form.put("customer", properties.customer());
        form.put("sign", Kuaidi100Signer.querySign(paramJson, properties.key(), properties.customer()));
        form.put("param", paramJson);
        JsonNode response = post(queryEndpoint, form, "实时查询");

        // 失败的响应是 {"result":false,"returnCode":"…","message":"…"}；成功的响应没有 result 字段
        JsonNode result = response.get("result");
        if (result != null && result.isBoolean() && !result.booleanValue()) {
            String returnCode = Kuaidi100ResultParser.text(response, "returnCode");
            if (CODE_NO_RESULT.equals(returnCode)) {
                return Optional.empty();
            }
            throw new LogisticsTrackException(returnCode, "物流实时查询失败：returnCode=" + returnCode + "，"
                    + Kuaidi100ResultParser.text(response, "message"));
        }
        TrackResult parsed = Kuaidi100ResultParser.parse(response);
        if (parsed == null) {
            throw new LogisticsTrackException(null, "物流实时查询的响应里没有运单号");
        }
        return Optional.of(parsed);
    }

    private JsonNode post(URI endpoint, Map<String, String> form, String action) {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> field : form.entrySet()) {
            if (!body.isEmpty()) {
                body.append('&');
            }
            body.append(field.getKey()).append('=').append(URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8));
        }
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(properties.timeout())
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new LogisticsTrackException("物流" + action + "请求失败：" + e, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LogisticsTrackException("物流" + action + "请求被中断", e);
        }
        if (response.statusCode() != 200) {
            throw new LogisticsTrackException(null, "物流" + action + "返回 HTTP " + response.statusCode() + "：" + abbreviate(response.body()));
        }
        try {
            JsonNode root = json.readTree(response.body());
            if (root == null || !root.isObject()) {
                throw new LogisticsTrackException(null, "物流" + action + "的响应不是 JSON 对象");
            }
            return root;
        } catch (JacksonException e) {
            throw new LogisticsTrackException("物流" + action + "的响应不是合法的 JSON", e);
        }
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }
}
