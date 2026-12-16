package com.chainstore.fulfillment.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.TrackPush;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.dto.Kuaidi100CallbackRspDTO;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100Properties;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100PushParser;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.service.Kuaidi100CallbackService;
import com.chainstore.fulfillment.service.ShipmentTraceIngestionService;
import com.chainstore.fulfillment.service.TrackNotifyLogService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 快递 100 异步推送回调处理实现：验签 → 反查包裹 → 切商户上下文幂等入库 → 独立事务记推送日志。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class Kuaidi100CallbackServiceImpl implements Kuaidi100CallbackService {

    private static final String PROVIDER_KUAIDI100 = "KUAIDI100";
    private static final String PROVIDER_KUAIDI100_MOCK = "KUAIDI100_MOCK";

    private final Kuaidi100Properties properties;
    private final Kuaidi100PushParser pushParser;
    private final LogisticsCompanyQueryMapper logisticsCompanyQueryMapper;
    private final ShipmentMapper shipmentMapper;
    private final ShipmentTraceIngestionService ingestionService;
    private final TrackNotifyLogService notifyLogService;

    @Override
    public Kuaidi100CallbackRspDTO handlePush(String param, String sign) {
        String provider = resolveProvider();
        TrackPush push = pushParser.parse(param, sign);
        TrackResult result = push.result();
        String providerCode = result == null ? null : result.providerCompanyCode();
        String waybillNo = result == null ? null : result.waybillNo();

        List<LogisticsCompany> companies = (providerCode == null || providerCode.isBlank())
                ? List.of()
                : logisticsCompanyQueryMapper.selectByProviderCode(providerCode);
        String logCompanyCode = companies.isEmpty() ? providerCode : companies.getFirst().getCode();

        if (!push.signatureValid()) {
            notifyLogService.record(provider, logCompanyCode, waybillNo, param, false, "INVALID_SIGNATURE");
            log.warn("logistics.callback.invalid_signature providerCode={} waybillNo={}", providerCode, waybillNo);
            return Kuaidi100CallbackRspDTO.invalidSignature();
        }

        if (result == null || providerCode == null || providerCode.isBlank() || waybillNo == null || waybillNo.isBlank()) {
            notifyLogService.record(provider, logCompanyCode, waybillNo, param, true, "EMPTY_RESULT");
            log.info("logistics.callback.empty_result status={} message={}", push.monitorStatus(), push.message());
            return Kuaidi100CallbackRspDTO.ok();
        }

        try {
            List<Shipment> matchedShipments = new ArrayList<>();
            for (LogisticsCompany company : companies) {
                matchedShipments.addAll(
                        shipmentMapper.selectByCompanyAndWaybillAcrossMerchants(company.getCode(), waybillNo));
            }
            if (matchedShipments.isEmpty()) {
                notifyLogService.record(provider, logCompanyCode, waybillNo, param, true, "NOT_FOUND");
                log.info("logistics.callback.not_found companyCode={} waybillNo={}", logCompanyCode, waybillNo);
                return Kuaidi100CallbackRspDTO.ok();
            }

            if (matchedShipments.size() != 1) {
                notifyLogService.record(provider, logCompanyCode, waybillNo, param, true, "AMBIGUOUS");
                return Kuaidi100CallbackRspDTO.ok();
            }

            Shipment shipment = matchedShipments.getFirst();
            boolean applied = MerchantContext.callAs(shipment.getMerchantId(),
                    () -> ingestionService.applyTrackResult(shipment.getId(), result));
            notifyLogService.record(provider, logCompanyCode, waybillNo, param, true,
                    applied ? "PROCESSED" : "AMBIGUOUS");
            return Kuaidi100CallbackRspDTO.ok();
        } catch (RuntimeException e) {
            notifyLogService.record(provider, logCompanyCode, waybillNo, param, true, "FAILED");
            log.error("logistics.callback.failed companyCode={} waybillNo={} err={}",
                    logCompanyCode, waybillNo, e.getMessage(), e);
            return Kuaidi100CallbackRspDTO.serverError();
        }
    }

    private String resolveProvider() {
        String baseUrl = properties.baseUrl();
        if (baseUrl != null && baseUrl.toLowerCase(Locale.ROOT).contains("kuaidi100.com")) {
            return PROVIDER_KUAIDI100;
        }
        return PROVIDER_KUAIDI100_MOCK;
    }
}
