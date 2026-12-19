package com.chainstore.mock.logistics.service.impl;

import com.chainstore.mock.logistics.config.LogisticsProperties;
import com.chainstore.mock.logistics.mapper.PushLogMapper;
import com.chainstore.mock.logistics.mapper.PushTaskMapper;
import com.chainstore.mock.logistics.model.PushLog;
import com.chainstore.mock.logistics.model.PushTask;
import com.chainstore.mock.logistics.model.Waybill;
import com.chainstore.mock.logistics.model.WaybillTrace;
import com.chainstore.mock.logistics.service.PushService;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@link PushService} 实现。 */
@Service
public class PushServiceImpl implements PushService {

    private static final Logger log = LoggerFactory.getLogger(PushServiceImpl.class);
    private static final int BATCH = 100;
    private static final int MAX_RESPONSE_BODY_LENGTH = 1000;
    private static final int MAX_ERROR_LENGTH = 500;

    private final PushTaskMapper pushTaskMapper;
    private final PushLogMapper pushLogMapper;
    private final LogisticsProperties properties;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public PushServiceImpl(PushTaskMapper pushTaskMapper, PushLogMapper pushLogMapper, LogisticsProperties properties,
            JsonMapper json, Clock clock) {
        this.pushTaskMapper = pushTaskMapper;
        this.pushLogMapper = pushLogMapper;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(properties.pushTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public long enqueue(Waybill waybill, List<WaybillTrace> tracesNewestFirst, String triggerType, String monitorStatus) {
        LocalDateTime now = LocalDateTime.now(clock);
        String param = json.writeValueAsString(ResultBuilder.pushParam(waybill, tracesNewestFirst, monitorStatus));
        String salt = waybill.getSalt();
        String sign = salt == null || salt.isEmpty() ? null : Kuaidi100Sign.push(param, salt);
        pushTaskMapper.supersedePending(waybill.getId(), PushTask.STATUS_SUPERSEDED, PushTask.STATUS_PENDING, now);
        PushTask task = new PushTask();
        task.setWaybillId(waybill.getId());
        task.setTriggerType(triggerType);
        task.setCallbackUrl(waybill.getCallbackUrl());
        task.setParam(param);
        task.setSign(sign);
        task.setStatus(PushTask.STATUS_PENDING);
        task.setAttempts(0);
        task.setNextAttemptAt(now);
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        pushTaskMapper.insert(task);
        return task.getId();
    }

    @Override
    public int dispatchDue() {
        List<Long> due = pushTaskMapper.selectDueTaskIds(PushTask.STATUS_PENDING, LocalDateTime.now(clock), BATCH);
        int sent = 0;
        for (Long taskId : due) {
            if (dispatch(taskId)) {
                sent++;
            }
        }
        return sent;
    }

    @Override
    public boolean dispatch(long taskId) {
        if (pushTaskMapper.claimTask(taskId, PushTask.STATUS_SENDING, PushTask.STATUS_PENDING, LocalDateTime.now(clock)) != 1) {
            return false;
        }
        PushTask task = pushTaskMapper.selectById(taskId);
        if (task == null) {
            throw new IllegalStateException("推送任务不存在：" + taskId);
        }
        int attempt = (task.getAttempts() == null ? 0 : task.getAttempts()) + 1;
        Integer httpStatus = null;
        String responseBody = null;
        String error = null;
        boolean success = false;
        try {
            HttpResponse<String> response = http.send(request(task), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            httpStatus = response.statusCode();
            responseBody = response.body();
            if (httpStatus < 200 || httpStatus >= 300) {
                error = "回调地址返回 HTTP " + httpStatus;
            } else if (!accepted(responseBody)) {
                error = "响应体不是 {\"result\":true,...}";
            } else {
                success = true;
            }
        } catch (IOException | IllegalArgumentException e) {
            error = "请求失败：" + e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "请求被中断";
        } catch (RuntimeException e) {
            error = "请求失败：" + e;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        PushLog pushLog = new PushLog();
        pushLog.setTaskId(task.getId());
        pushLog.setWaybillId(task.getWaybillId());
        pushLog.setAttempt(attempt);
        pushLog.setSuccess(success);
        pushLog.setHttpStatus(httpStatus);
        pushLog.setResponseBody(truncate(responseBody, MAX_RESPONSE_BODY_LENGTH));
        pushLog.setError(truncate(error, MAX_ERROR_LENGTH));
        pushLog.setCreatedAt(now);
        pushLogMapper.insert(pushLog);

        List<Duration> delays = properties.pushRetryDelays();
        if (success) {
            pushTaskMapper.finishAttempt(task.getId(), PushTask.STATUS_SUCCESS, attempt, now, now, PushTask.STATUS_SENDING);
        } else if (attempt > delays.size()) {
            pushTaskMapper.finishAttempt(task.getId(), PushTask.STATUS_ABANDONED, attempt, now, now, PushTask.STATUS_SENDING);
            log.warn("推送任务 {} 连续 {} 次失败，已放弃：{}", task.getId(), attempt, error);
        } else {
            pushTaskMapper.finishAttempt(task.getId(), PushTask.STATUS_PENDING, attempt, now.plus(delays.get(attempt - 1)), now,
                    PushTask.STATUS_SENDING);
        }
        return true;
    }

    @Override
    public int releaseSending() {
        return pushTaskMapper.releaseSending(PushTask.STATUS_PENDING, PushTask.STATUS_SENDING, LocalDateTime.now(clock));
    }

    private HttpRequest request(PushTask task) {
        StringBuilder form = new StringBuilder();
        if (task.getSign() != null) {
            form.append("sign=").append(URLEncoder.encode(task.getSign(), StandardCharsets.UTF_8)).append('&');
        }
        form.append("param=").append(URLEncoder.encode(task.getParam(), StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(URI.create(task.getCallbackUrl()))
                .timeout(properties.pushTimeout())
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(form.toString(), StandardCharsets.UTF_8))
                .build();
    }

    private boolean accepted(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        try {
            JsonNode result = json.readTree(body).get("result");
            return result != null && (result.isBoolean() ? result.booleanValue() : "true".equalsIgnoreCase(result.asString()));
        } catch (JacksonException e) {
            return false;
        }
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max);
    }
}
