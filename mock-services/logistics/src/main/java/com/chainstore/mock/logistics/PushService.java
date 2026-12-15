package com.chainstore.mock.logistics;

import com.chainstore.mock.logistics.WaybillStore.PushTask;
import com.chainstore.mock.logistics.WaybillStore.Trace;
import com.chainstore.mock.logistics.WaybillStore.Waybill;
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
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 向订阅方的 callbackurl 推送全量轨迹。
 *
 * <p>请求：POST 表单 {@code param}（JSON）和 {@code sign} = MD5(param + salt) 大写（订阅时没给 salt 就不带 sign）。
 * 接收方返回 HTTP 2xx 且响应体是 {@code {"result":true,...}} 才算成功；否则按 {@code push-retry-delays} 重试，
 * 用完仍失败就放弃这次推送，等下一次轨迹更新再推。
 */
@Component
public class PushService {

    public static final String TRIGGER_SUBSCRIBE = "SUBSCRIBE";
    public static final String TRIGGER_AUTO = "AUTO";
    public static final String TRIGGER_MANUAL = "MANUAL";
    public static final String TRIGGER_RESEND = "RESEND";

    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    private static final int BATCH = 100;

    private final WaybillStore store;
    private final LogisticsProperties properties;
    private final JsonMapper json;
    private final Clock clock;
    private final HttpClient http;

    public PushService(WaybillStore store, LogisticsProperties properties, JsonMapper json, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(properties.pushTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    /**
     * 生成一条待推送任务（在调用方的事务里）。param 在这时定稿，重试时原样重发。
     *
     * @param monitorStatus 推送里的监控状态：polling / shutdown；手动重发用 updateall
     * @return 任务 ID
     */
    public long enqueue(Waybill waybill, List<Trace> tracesNewestFirst, String triggerType, String monitorStatus) {
        LocalDateTime now = LocalDateTime.now(clock);
        String param = json.writeValueAsString(ResultBuilder.pushParam(waybill, tracesNewestFirst, monitorStatus));
        String salt = waybill.salt();
        String sign = salt == null || salt.isEmpty() ? null : Kuaidi100Sign.push(param, salt);
        store.supersedePending(waybill.id(), now);
        return store.insertTask(waybill.id(), triggerType, waybill.callbackUrl(), param, sign, now);
    }

    /** 推送所有到期的任务，返回处理的条数。 */
    public int dispatchDue() {
        List<Long> due = store.dueTasks(LocalDateTime.now(clock), BATCH);
        int sent = 0;
        for (Long taskId : due) {
            if (dispatch(taskId)) {
                sent++;
            }
        }
        return sent;
    }

    /** 立即推送一条任务（不看重试时间）。@return 是否由这次调用发出了请求 */
    public boolean dispatch(long taskId) {
        if (!store.claimTask(taskId, LocalDateTime.now(clock))) {
            return false;
        }
        PushTask task = store.task(taskId).orElseThrow();
        int attempt = task.attempts() + 1;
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
        store.insertLog(task.id(), task.waybillId(), attempt, success, httpStatus, responseBody, error, now);
        List<Duration> delays = properties.pushRetryDelays();
        if (success) {
            store.finishAttempt(task.id(), WaybillStore.TASK_SUCCESS, attempt, now, now);
        } else if (attempt > delays.size()) {
            store.finishAttempt(task.id(), WaybillStore.TASK_ABANDONED, attempt, now, now);
            log.warn("推送任务 {} 连续 {} 次失败，已放弃：{}", task.id(), attempt, error);
        } else {
            store.finishAttempt(task.id(), WaybillStore.TASK_PENDING, attempt, now.plus(delays.get(attempt - 1)), now);
        }
        return true;
    }

    private HttpRequest request(PushTask task) {
        StringBuilder form = new StringBuilder();
        if (task.sign() != null) {
            form.append("sign=").append(URLEncoder.encode(task.sign(), StandardCharsets.UTF_8)).append('&');
        }
        form.append("param=").append(URLEncoder.encode(task.param(), StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(URI.create(task.callbackUrl()))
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
}
