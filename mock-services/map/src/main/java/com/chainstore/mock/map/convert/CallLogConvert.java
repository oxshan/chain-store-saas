package com.chainstore.mock.map.convert;

import com.chainstore.mock.map.dto.CallLogRspDTO;
import com.chainstore.mock.map.model.CallLog;

public final class CallLogConvert {

    private CallLogConvert() {
    }

    public static CallLogRspDTO toRsp(CallLog log) {
        CallLogRspDTO dto = new CallLogRspDTO();
        dto.setId(log.getId());
        dto.setApi(log.getApi());
        dto.setRequestQuery(log.getRequestQuery());
        dto.setClientIp(log.getClientIp());
        dto.setStatus(log.getStatus());
        dto.setInfocode(log.getInfocode());
        dto.setResponseBody(log.getResponseBody());
        dto.setDurationMs(log.getDurationMs());
        dto.setCreatedAt(log.getCreatedAt());
        return dto;
    }
}
