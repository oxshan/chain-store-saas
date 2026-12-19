package com.chainstore.mock.sms.controller;

import com.chainstore.mock.sms.dto.SmsErrorRspDTO;
import com.chainstore.mock.sms.dto.SmsMessageRspDTO;
import com.chainstore.mock.sms.dto.SmsSendRspDTO;
import com.chainstore.mock.sms.service.SignatureVerifier;
import com.chainstore.mock.sms.service.SmsMessageService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 模拟短信通道的接口。
 *
 * <ul>
 *   <li>{@code POST /sms/send}：发送短信（需要签名），存下来并返回消息 ID；</li>
 *   <li>{@code GET /api/messages}、{@code GET /api/messages/latest}：给自动化测试查短信用（不需要签名，模拟服务不对外网开放）。</li>
 * </ul>
 */
@RestController
public class SmsApiController {

    private static final Pattern PHONE = Pattern.compile("^\\+?\\d{5,20}$");
    private static final Pattern TEMPLATE_CODE = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final int MAX_PARAMS = 20;
    private static final int MAX_PARAM_LENGTH = 200;

    private final SignatureVerifier verifier;
    private final SmsMessageService smsMessageService;
    private final JsonMapper json;

    public SmsApiController(SignatureVerifier verifier, SmsMessageService smsMessageService, JsonMapper json) {
        this.verifier = verifier;
        this.smsMessageService = smsMessageService;
        this.json = json;
    }

    @PostMapping(value = "/sms/send", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> send(
            @RequestHeader(value = SignatureVerifier.HEADER_APP_KEY, required = false) String appKey,
            @RequestHeader(value = SignatureVerifier.HEADER_TIMESTAMP, required = false) String timestamp,
            @RequestHeader(value = SignatureVerifier.HEADER_NONCE, required = false) String nonce,
            @RequestHeader(value = SignatureVerifier.HEADER_SIGNATURE, required = false) String signature,
            @RequestBody(required = false) byte[] body) {
        byte[] raw = body == null ? new byte[0] : body;
        // 先验签再解析请求体：签名覆盖请求体原文
        String failure = verifier.verify(appKey, timestamp, nonce, signature, raw);
        if (failure != null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new SmsErrorRspDTO("SIGNATURE_INVALID", failure));
        }
        JsonNode root;
        try {
            root = json.readTree(raw);
        } catch (JacksonException e) {
            return badRequest("请求体不是合法的 JSON");
        }
        if (root == null || !root.isObject()) {
            return badRequest("请求体必须是 JSON 对象");
        }
        String phone = text(root.get("phone"));
        String templateCode = text(root.get("templateCode"));
        if (phone == null || !PHONE.matcher(phone).matches()) {
            return badRequest("phone 不正确");
        }
        if (templateCode == null || !TEMPLATE_CODE.matcher(templateCode).matches()) {
            return badRequest("templateCode 不正确");
        }
        Map<String, String> params = new LinkedHashMap<>();
        JsonNode paramsNode = root.get("params");
        if (paramsNode != null && !paramsNode.isNull()) {
            if (!paramsNode.isObject() || paramsNode.size() > MAX_PARAMS) {
                return badRequest("params 必须是对象，且不超过 " + MAX_PARAMS + " 个");
            }
            for (Map.Entry<String, JsonNode> entry : paramsNode.properties()) {
                JsonNode value = entry.getValue();
                if (value == null || value.isNull() || value.isContainer()) {
                    return badRequest("params." + entry.getKey() + " 必须是字符串或数字");
                }
                String text = value.asString();
                if (text.length() > MAX_PARAM_LENGTH) {
                    return badRequest("params." + entry.getKey() + " 过长");
                }
                params.put(entry.getKey(), text);
            }
        }
        SmsMessageRspDTO saved = smsMessageService.save(phone, templateCode, params);
        return ResponseEntity.ok(new SmsSendRspDTO(saved.getMessageId()));
    }

    @GetMapping("/api/messages")
    public List<SmsMessageRspDTO> messages(@RequestParam(required = false) String phone,
            @RequestParam(defaultValue = "200") int limit) {
        return smsMessageService.recent(phone, limit);
    }

    @GetMapping("/api/messages/latest")
    public ResponseEntity<Object> latest(@RequestParam String phone) {
        return smsMessageService.latest(phone).<ResponseEntity<Object>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new SmsErrorRspDTO("NOT_FOUND", "这个手机号还没有收到短信")));
    }

    private static String text(JsonNode node) {
        return node != null && node.isString() ? node.asString().trim() : null;
    }

    private static ResponseEntity<Object> badRequest(String message) {
        return ResponseEntity.badRequest().body(new SmsErrorRspDTO("BAD_REQUEST", message));
    }
}
