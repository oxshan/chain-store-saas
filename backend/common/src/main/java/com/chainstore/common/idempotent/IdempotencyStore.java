package com.chainstore.common.idempotent;

/** 幂等记录的存储。 */
public interface IdempotencyStore {

    /**
     * 尝试占用这个 key。
     *
     * @return 占用结果：首次请求、正在处理中、或已有结果
     */
    Begin begin(String key);

    /** 保存处理结果（保留 24 小时）。 */
    void complete(String key, StoredResponse response);

    /** 处理失败、没有可重放的结果时释放 key，允许客户端用同一个 key 重试。 */
    void release(String key);

    /**
     * @param state    状态
     * @param response {@link State#COMPLETED} 时为已保存的结果
     */
    record Begin(State state, StoredResponse response) {
    }

    enum State {
        /** 首次请求，继续处理 */
        ACQUIRED,
        /** 同一个 key 的请求正在处理 */
        IN_PROGRESS,
        /** 已有结果，直接重放 */
        COMPLETED
    }

    /**
     * @param status HTTP 状态码
     * @param body   响应体 JSON
     */
    record StoredResponse(int status, String body) {
    }
}
