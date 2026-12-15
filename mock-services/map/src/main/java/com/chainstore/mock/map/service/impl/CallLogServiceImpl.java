package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.config.MapProperties;
import com.chainstore.mock.map.convert.CallLogConvert;
import com.chainstore.mock.map.dto.CallLogRspDTO;
import com.chainstore.mock.map.mapper.CallLogMapper;
import com.chainstore.mock.map.model.CallLog;
import com.chainstore.mock.map.service.CallLogService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class CallLogServiceImpl implements CallLogService {

    private static final Pattern SECRET_PARAM = Pattern.compile("(^|&)(key|sig)=([^&]*)");
    private static final Pattern STATUS = Pattern.compile("\"status\"\\s*:\\s*\"(\\d)\"");
    private static final Pattern INFOCODE = Pattern.compile("\"infocode\"\\s*:\\s*\"(\\d+)\"");
    private static final int MAX_QUERY_LENGTH = 2000;
    /** 每记这么多条清理一次超出保留条数的旧记录。 */
    private static final int CLEANUP_EVERY = 100;

    private final CallLogMapper mapper;
    private final Clock clock;
    private final int retention;

    public CallLogServiceImpl(CallLogMapper mapper, Clock clock, MapProperties properties) {
        this.mapper = mapper;
        this.clock = clock;
        this.retention = properties.callLogRetention();
    }

    @Override
    public void record(String api, String requestQuery, String clientIp, String responseBody, int durationMs) {
        CallLog log = new CallLog();
        log.setApi(api.length() > 32 ? api.substring(0, 32) : api);
        String query = mask(requestQuery == null ? "" : requestQuery);
        log.setRequestQuery(query.length() > MAX_QUERY_LENGTH ? query.substring(0, MAX_QUERY_LENGTH) : query);
        log.setClientIp(clientIp);
        log.setStatus(find(STATUS, responseBody));
        log.setInfocode(find(INFOCODE, responseBody));
        log.setResponseBody(responseBody);
        log.setDurationMs(durationMs);
        log.setCreatedAt(LocalDateTime.now(clock));
        mapper.insert(log);
        if (log.getId() % CLEANUP_EVERY == 0) {
            mapper.deleteBelowId(log.getId() - retention + 1);
        }
    }

    @Override
    public List<CallLogRspDTO> recent(String api, int limit) {
        return mapper.selectRecent(api, Math.clamp(limit, 1, 500)).stream().map(CallLogConvert::toRsp).toList();
    }

    /** key、sig 只保留前 4 位。 */
    static String mask(String query) {
        Matcher m = SECRET_PARAM.matcher(query);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = m.group(3);
            String masked = value.length() <= 4 ? "****" : value.substring(0, 4) + "****";
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2) + "=" + masked));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String find(Pattern pattern, String text) {
        if (text == null) {
            return null;
        }
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }
}
