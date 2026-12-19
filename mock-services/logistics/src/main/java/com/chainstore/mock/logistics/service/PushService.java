package com.chainstore.mock.logistics.service;

import com.chainstore.mock.logistics.model.Waybill;
import com.chainstore.mock.logistics.model.WaybillTrace;
import java.util.List;

/**
 * 向订阅方的 callbackurl 推送全量轨迹。
 *
 * <p>请求：POST 表单 {@code param}（JSON）和 {@code sign} = MD5(param + salt) 大写（订阅时没给 salt 就不带 sign）。
 * 接收方返回 HTTP 2xx 且响应体是 {@code {"result":true,...}} 才算成功；否则按 {@code push-retry-delays} 重试，
 * 用完仍失败就放弃这次推送，等下一次轨迹更新再推。
 */
public interface PushService {

    String TRIGGER_SUBSCRIBE = "SUBSCRIBE";
    String TRIGGER_AUTO = "AUTO";
    String TRIGGER_MANUAL = "MANUAL";
    String TRIGGER_RESEND = "RESEND";

    String TASK_PENDING = "PENDING";
    String TASK_SENDING = "SENDING";
    String TASK_SUCCESS = "SUCCESS";
    String TASK_ABANDONED = "ABANDONED";
    String TASK_SUPERSEDED = "SUPERSEDED";

    /**
     * 生成一条待推送任务（在调用方的事务里）。param 在这时定稿，重试时原样重发。
     *
     * @param monitorStatus 推送里的监控状态：polling / shutdown；手动重发用 updateall
     * @return 任务 ID
     */
    long enqueue(Waybill waybill, List<WaybillTrace> tracesNewestFirst, String triggerType, String monitorStatus);

    /** 推送所有到期的任务，返回处理的条数。 */
    int dispatchDue();

    /** 立即推送一条任务（不看重试时间）。@return 是否由这次调用发出了请求 */
    boolean dispatch(long taskId);

    /** 服务重启时把上次没发完的任务放回待推送。 */
    int releaseSending();
}
