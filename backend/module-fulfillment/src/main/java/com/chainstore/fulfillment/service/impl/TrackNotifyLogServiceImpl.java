package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.mapper.TrackNotifyLogMapper;
import com.chainstore.fulfillment.model.TrackNotifyLog;
import com.chainstore.fulfillment.service.TrackNotifyLogService;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 物流推送日志服务实现（REQUIRES_NEW 独立事务）。 */
@Service
@RequiredArgsConstructor
public class TrackNotifyLogServiceImpl implements TrackNotifyLogService {

    private static final int MAX_COMPANY_CODE_LEN = 32;
    private static final int MAX_WAYBILL_NO_LEN = 64;
    private static final int MAX_PROCESS_RESULT_LEN = 64;

    private final TrackNotifyLogMapper trackNotifyLogMapper;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            String provider,
            String companyCode,
            String waybillNo,
            String rawBody,
            boolean signatureValid,
            String processResult) {
        TrackNotifyLog entity = new TrackNotifyLog();
        entity.setProvider(provider);
        entity.setCompanyCode(truncate(companyCode, MAX_COMPANY_CODE_LEN));
        entity.setWaybillNo(truncate(waybillNo, MAX_WAYBILL_NO_LEN));
        entity.setRawBody(rawBody);
        entity.setSignatureValid(signatureValid);
        entity.setProcessResult(truncate(processResult, MAX_PROCESS_RESULT_LEN));
        entity.setCreatedAt(LocalDateTime.now(clock));
        trackNotifyLogMapper.insert(entity);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
