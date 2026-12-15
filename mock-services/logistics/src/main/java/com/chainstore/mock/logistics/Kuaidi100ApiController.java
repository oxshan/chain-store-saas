package com.chainstore.mock.logistics;

import com.chainstore.mock.logistics.WaybillService.SubscribeOutcome;
import com.chainstore.mock.logistics.WaybillStore.Waybill;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 仿快递 100 的两个接口（路径、表单字段、签名、返回结构、错误码与官方文档一致）：
 *
 * <ul>
 *   <li>{@code POST /poll/query.do} 实时查询；</li>
 *   <li>{@code POST /poll} 订阅。</li>
 * </ul>
 * 和快递 100 一样，出错时也是 HTTP 200，靠响应体里的 {@code returnCode} 区分。
 */
@RestController
public class Kuaidi100ApiController {

    private static final Pattern COMPANY = Pattern.compile("^[a-z0-9]{2,32}$");
    private static final int MIN_NUMBER_LENGTH = 6;
    private static final int MAX_NUMBER_LENGTH = 40;
    private static final int MAX_CALLBACK_URL_LENGTH = 1024;
    private static final int MAX_SALT_LENGTH = 128;

    private final LogisticsProperties properties;
    private final WaybillService waybills;
    private final WaybillStore store;
    private final JsonMapper json;

    public Kuaidi100ApiController(LogisticsProperties properties, WaybillService waybills, WaybillStore store, JsonMapper json) {
        this.properties = properties;
        this.waybills = waybills;
        this.store = store;
        this.json = json;
    }

    /** 实时查询。{@code sign} = MD5(param + key + customer) 转大写。运单不存在时自动创建，带一条「已揽收」轨迹。 */
    @PostMapping(value = "/poll/query.do", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> query(@RequestParam(required = false) String customer,
            @RequestParam(required = false) String sign,
            @RequestParam(required = false) String signType,
            @RequestParam(required = false) String param) {
        if (isBlank(customer) || isBlank(sign) || isBlank(param)) {
            return failure("400", "数据不完整");
        }
        if (!sameText(properties.customer(), customer.trim())) {
            return failure("400", "找不到对应公司");
        }
        // 只模拟默认的 MD5 签名
        if (!isBlank(signType) && !"MD5".equalsIgnoreCase(signType.trim())) {
            return failure("503", "验证签名失败");
        }
        if (!Kuaidi100Sign.matches(Kuaidi100Sign.query(param, properties.key(), properties.customer()), sign)) {
            return failure("503", "验证签名失败");
        }
        JsonNode root = parseObject(param);
        if (root == null) {
            return failure("501", "请求数据格式错误");
        }
        String com = text(root, "com");
        String num = text(root, "num");
        if (com == null || num == null) {
            return failure("400", "数据不完整");
        }
        if (!COMPANY.matcher(com).matches()) {
            return failure("401", "不支持此快递公司");
        }
        if (!validNumber(num)) {
            return failure("500", "查询无结果，请隔段时间再查");
        }
        Waybill waybill = waybills.findOrCreate(com, num);
        boolean ascending = "asc".equalsIgnoreCase(text(root, "order"));
        return ResultBuilder.lastResult(waybill, store.traces(waybill.id()), text(root, "resultv2"), ascending);
    }

    /** 订阅。授权 key 放在 param 里；成功后马上向 callbackurl 推送一次当前的全量轨迹，之后每次状态推进都推送。 */
    @PostMapping(value = "/poll", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> subscribe(@RequestParam(required = false) String schema,
            @RequestParam(required = false) String param) {
        JsonNode root = isBlank(param) ? null : parseObject(param);
        if (root == null) {
            return failure("701", "订阅方的订阅数据存在错误");
        }
        String key = text(root, "key");
        if (key == null || !sameText(properties.key(), key)) {
            return failure("600", "您不是合法的订阅者（授权Key出错）");
        }
        String company = text(root, "company");
        if (company == null || !COMPANY.matcher(company).matches()) {
            return failure("700", "不支持的快递公司");
        }
        String number = text(root, "number");
        JsonNode parameters = root.get("parameters");
        String callbackUrl = parameters == null ? null : text(parameters, "callbackurl");
        String salt = parameters == null ? null : text(parameters, "salt");
        if (number == null || !validNumber(number) || !validCallbackUrl(callbackUrl)
                || (salt != null && salt.length() > MAX_SALT_LENGTH)) {
            return failure("701", "订阅方的订阅数据存在错误");
        }
        SubscribeOutcome outcome = waybills.subscribe(company, number, callbackUrl, salt,
                text(parameters, "resultv2"), text(parameters, "phone"));
        if (outcome == SubscribeOutcome.DUPLICATE) {
            return failure("501", "重复订阅");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("result", true);
        body.put("returnCode", "200");
        body.put("message", "提交成功");
        return body;
    }

    private JsonNode parseObject(String text) {
        try {
            JsonNode node = json.readTree(text);
            return node != null && node.isObject() ? node : null;
        } catch (JacksonException e) {
            return null;
        }
    }

    /** 取字符串字段（数字也按字符串读）；缺失、为 null、为空串时返回 null。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainer()) {
            return null;
        }
        String text = value.asString().trim();
        return text.isEmpty() ? null : text;
    }

    private static boolean validNumber(String number) {
        return number.length() >= MIN_NUMBER_LENGTH && number.length() <= MAX_NUMBER_LENGTH;
    }

    private static boolean validCallbackUrl(String url) {
        if (url == null || url.length() > MAX_CALLBACK_URL_LENGTH) {
            return false;
        }
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            return uri.getHost() != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static boolean sameText(String expected, String actual) {
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static Map<String, Object> failure(String returnCode, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("result", false);
        body.put("returnCode", returnCode);
        body.put("message", message);
        return body;
    }
}
