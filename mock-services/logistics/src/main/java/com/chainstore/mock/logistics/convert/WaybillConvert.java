package com.chainstore.mock.logistics.convert;

import com.chainstore.mock.logistics.bo.PushLogDetailBO;
import com.chainstore.mock.logistics.bo.WaybillPageBO;
import com.chainstore.mock.logistics.bo.WaybillTracePageBO;
import com.chainstore.mock.logistics.dto.PushLogRspDTO;
import com.chainstore.mock.logistics.dto.PushTaskRspDTO;
import com.chainstore.mock.logistics.dto.WaybillRspDTO;
import com.chainstore.mock.logistics.dto.WaybillTraceRspDTO;
import com.chainstore.mock.logistics.model.PushTask;
import com.chainstore.mock.logistics.model.Waybill;
import com.chainstore.mock.logistics.model.WaybillTrace;

public final class WaybillConvert {

    private WaybillConvert() {
    }

    public static WaybillRspDTO toRsp(Waybill w) {
        WaybillRspDTO dto = new WaybillRspDTO();
        dto.setCom(w.getCom());
        dto.setNum(w.getNum());
        dto.setState(w.getStateCode());
        dto.setStateName(w.resolveState().displayName());
        dto.setMonitorStatus(w.getMonitorStatus());
        dto.setAutoAdvance(Boolean.TRUE.equals(w.getAutoAdvance()));
        dto.setNextAdvanceAt(w.getNextAdvanceAt());
        dto.setSubscribed(Boolean.TRUE.equals(w.getSubscribed()));
        dto.setCallbackUrl(w.getCallbackUrl());
        dto.setResultv2(w.getResultv2());
        dto.setCreatedAt(w.getCreatedAt());
        dto.setUpdatedAt(w.getUpdatedAt());
        return dto;
    }

    public static WaybillTraceRspDTO toTraceRsp(WaybillTrace t) {
        return new WaybillTraceRspDTO(t.getTraceTime(), t.getStateCode(), t.resolveState().displayName(), t.getContext());
    }

    public static PushTaskRspDTO toPushTaskRsp(PushTask t) {
        return new PushTaskRspDTO(t.getId(), t.getTriggerType(), t.getStatus(),
                t.getAttempts() == null ? 0 : t.getAttempts(), t.getParam(), t.getSign(),
                t.getNextAttemptAt(), t.getCreatedAt());
    }

    public static PushLogRspDTO toPushLogRsp(PushLogDetailBO l) {
        return new PushLogRspDTO(l.getTaskId(), l.getAttempt() == null ? 0 : l.getAttempt(),
                Boolean.TRUE.equals(l.getSuccess()), l.getHttpStatus(), l.getResponseBody(), l.getError(), l.getCreatedAt());
    }

    public static WaybillPageBO toPageBO(Waybill w) {
        WaybillPageBO bo = new WaybillPageBO();
        bo.setId(w.getId());
        bo.setCom(w.getCom());
        bo.setNum(w.getNum());
        bo.setState(w.resolveState());
        bo.setMonitorStatus(w.getMonitorStatus());
        bo.setFinished(w.finished());
        bo.setAutoAdvance(Boolean.TRUE.equals(w.getAutoAdvance()));
        bo.setNextAdvanceAt(w.getNextAdvanceAt());
        bo.setSubscribed(Boolean.TRUE.equals(w.getSubscribed()));
        bo.setCallbackUrl(w.getCallbackUrl());
        bo.setSalt(w.getSalt());
        bo.setResultv2(w.getResultv2());
        bo.setSubscribedAt(w.getSubscribedAt());
        return bo;
    }

    public static WaybillTracePageBO toTracePageBO(WaybillTrace t) {
        WaybillTracePageBO bo = new WaybillTracePageBO();
        bo.setTraceTime(t.getTraceTime());
        bo.setState(t.resolveState());
        bo.setContext(t.getContext());
        return bo;
    }
}
