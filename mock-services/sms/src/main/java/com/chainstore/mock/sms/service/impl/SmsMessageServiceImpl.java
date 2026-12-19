package com.chainstore.mock.sms.service.impl;

import com.chainstore.mock.sms.config.SmsProperties;
import com.chainstore.mock.sms.convert.SmsMessageConvert;
import com.chainstore.mock.sms.dto.SmsMessageRspDTO;
import com.chainstore.mock.sms.mapper.SmsMessageMapper;
import com.chainstore.mock.sms.model.SmsMessage;
import com.chainstore.mock.sms.service.SmsMessageService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** {@link SmsMessageService} 实现。 */
@Service
public class SmsMessageServiceImpl implements SmsMessageService {

    private static final int MAX_CONTENT_LENGTH = 500;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_]+)}");

    private final SmsMessageMapper mapper;
    private final SmsProperties properties;
    private final JsonMapper json;
    private final Clock clock;

    public SmsMessageServiceImpl(SmsMessageMapper mapper, SmsProperties properties, JsonMapper json, Clock clock) {
        this.mapper = mapper;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public SmsMessageRspDTO save(String phone, String templateCode, Map<String, String> params) {
        String messageId = UUID.randomUUID().toString().replace("-", "");
        String content = render(templateCode, params);
        LocalDateTime now = LocalDateTime.now(clock);
        SmsMessage entity = new SmsMessage();
        entity.setMessageId(messageId);
        entity.setPhone(phone);
        entity.setTemplateCode(templateCode);
        entity.setParams(json.writeValueAsString(params));
        entity.setContent(content);
        entity.setCreatedAt(now);
        mapper.insert(entity);
        return SmsMessageConvert.toRsp(entity);
    }

    @Override
    public List<SmsMessageRspDTO> recent(String phone, int limit) {
        int size = Math.clamp(limit, 1, MAX_LIST_SIZE);
        String normalizedPhone = phone == null || phone.isBlank() ? null : phone.trim();
        return mapper.selectRecent(normalizedPhone, size).stream().map(SmsMessageConvert::toRsp).toList();
    }

    @Override
    public Optional<SmsMessageRspDTO> latest(String phone) {
        return recent(phone, 1).stream().findFirst();
    }

    /** 按模板渲染；模板未登记或缺参数时不报错（模拟通道尽量把收到的东西展示出来）。 */
    String render(String templateCode, Map<String, String> params) {
        String template = properties.templates().get(templateCode);
        String content;
        if (template == null) {
            content = "[" + templateCode + "] " + params;
        } else {
            Matcher matcher = PLACEHOLDER.matcher(template);
            StringBuilder sb = new StringBuilder();
            while (matcher.find()) {
                String value = params.get(matcher.group(1));
                matcher.appendReplacement(sb, Matcher.quoteReplacement(value == null ? matcher.group() : value));
            }
            matcher.appendTail(sb);
            content = sb.toString();
        }
        return content.length() > MAX_CONTENT_LENGTH ? content.substring(0, MAX_CONTENT_LENGTH) : content;
    }
}
