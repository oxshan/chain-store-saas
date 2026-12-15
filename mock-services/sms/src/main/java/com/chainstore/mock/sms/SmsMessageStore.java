package com.chainstore.mock.sms;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 收到的短信：按模板渲染内容后存库，按时间倒序查询。 */
@Component
public class SmsMessageStore {

    public static final int MAX_LIST_SIZE = 200;
    private static final int MAX_CONTENT_LENGTH = 500;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_]+)}");

    private final JdbcClient jdbc;
    private final SmsProperties properties;
    private final JsonMapper json;
    private final Clock clock;

    public SmsMessageStore(JdbcClient jdbc, SmsProperties properties, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    public record Message(String messageId, String phone, String templateCode, String content, LocalDateTime createdAt) {
    }

    public Message save(String phone, String templateCode, Map<String, String> params) {
        String messageId = UUID.randomUUID().toString().replace("-", "");
        String content = render(templateCode, params);
        LocalDateTime now = LocalDateTime.now(clock);
        jdbc.sql("""
                INSERT INTO sms_message (message_id, phone, template_code, params, content, created_at)
                VALUES (:messageId, :phone, :templateCode, :params, :content, :now)
                """)
                .param("messageId", messageId)
                .param("phone", phone)
                .param("templateCode", templateCode)
                .param("params", json.writeValueAsString(params))
                .param("content", content)
                .param("now", now)
                .update();
        return new Message(messageId, phone, templateCode, content, now);
    }

    /** 最近的短信，时间倒序，最多 {@link #MAX_LIST_SIZE} 条；phone 不为空时只看这个手机号。 */
    public List<Message> recent(String phone, int limit) {
        int size = Math.clamp(limit, 1, MAX_LIST_SIZE);
        boolean filtered = phone != null && !phone.isBlank();
        String sql = "SELECT message_id, phone, template_code, content, created_at FROM sms_message "
                + (filtered ? "WHERE phone = :phone " : "")
                + "ORDER BY id DESC LIMIT :size";
        JdbcClient.StatementSpec spec = jdbc.sql(sql).param("size", size);
        if (filtered) {
            spec = spec.param("phone", phone.trim());
        }
        return spec.query((rs, i) -> new Message(rs.getString("message_id"), rs.getString("phone"),
                rs.getString("template_code"), rs.getString("content"),
                rs.getObject("created_at", LocalDateTime.class))).list();
    }

    public Optional<Message> latest(String phone) {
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
