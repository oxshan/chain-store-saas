package com.chainstore.mock.map.service;

import com.chainstore.mock.map.dto.CallLogRspDTO;
import java.util.List;

/** 调用记录。 */
public interface CallLogService {

    /**
     * 记一条调用。
     *
     * @param api          geo / regeo / ip / inputtips，路径不存在时为请求路径
     * @param requestQuery 查询参数原文（key、sig 会被打码）
     */
    void record(String api, String requestQuery, String clientIp, String responseBody, int durationMs);

    /** 最近的调用，最新在前；api 为空表示全部接口。 */
    List<CallLogRspDTO> recent(String api, int limit);
}
