package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.dto.Kuaidi100CallbackRspDTO;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100Properties;
import com.chainstore.fulfillment.internal.logistics.Kuaidi100PushParser;
import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import com.chainstore.fulfillment.mapper.LogisticsCompanyQueryMapper;
import com.chainstore.fulfillment.mapper.ShipmentMapper;
import com.chainstore.fulfillment.model.Shipment;
import com.chainstore.fulfillment.service.ShipmentTraceIngestionService;
import com.chainstore.fulfillment.service.TrackNotifyLogService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.json.JsonMapper;

/** 快递 100 回调验签成功/失败与包裹匹配分发单元测试。 */
class Kuaidi100CallbackServiceImplTest {

    private static final String SALT = "callback-salt-0123456789";

    private Kuaidi100Properties properties;
    private Kuaidi100PushParser pushParser;
    private LogisticsCompanyQueryMapper companyMapper;
    private ShipmentMapper shipmentMapper;
    private ShipmentTraceIngestionService ingestionService;
    private TrackNotifyLogService notifyLogService;
    private Kuaidi100CallbackServiceImpl service;

    @BeforeEach
    void setUp() {
        properties = new Kuaidi100Properties(
                "http://localhost:8093",
                "TESTCUSTOMER",
                "testKey",
                "http://localhost:8080/api/callback/v1/logistics/kuaidi100",
                SALT,
                null);
        pushParser = new Kuaidi100PushParser(properties, JsonMapper.builder().build());
        companyMapper = mock(LogisticsCompanyQueryMapper.class);
        shipmentMapper = mock(ShipmentMapper.class);
        ingestionService = mock(ShipmentTraceIngestionService.class);
        notifyLogService = mock(TrackNotifyLogService.class);
        service = new Kuaidi100CallbackServiceImpl(
                properties, pushParser, companyMapper, shipmentMapper, ingestionService, notifyLogService);
    }

    @Test
    void rejectsInvalidSignatureAndLogsIt() {
        String param = """
                {"status":"polling","lastResult":{"com":"shunfeng","nu":"SF1001","state":"0","ischeck":"0","data":[]}}
                """.trim();
        LogisticsCompany sf = company("SF", "shunfeng");
        when(companyMapper.selectByProviderCode("shunfeng")).thenReturn(List.of(sf));

        Kuaidi100CallbackRspDTO rsp = service.handlePush(param, "WRONG_SIGN");

        assertThat(rsp.isResult()).isFalse();
        assertThat(rsp.getReturnCode()).isEqualTo("400");
        assertThat(rsp.getMessage()).isEqualTo("验签失败");
        verify(notifyLogService).record("KUAIDI100_MOCK", "SF", "SF1001", param, false, "INVALID_SIGNATURE");
        verify(shipmentMapper, never()).selectByCompanyAndWaybillAcrossMerchants(any(), any());
        verify(ingestionService, never()).applyTrackResult(any(), any());
    }

    @Test
    void validPushSwitchesToMatchedMerchantContextAndIngests() throws Exception {
        String param = """
                {"status":"polling","lastResult":{"com":"shunfeng","nu":"SF2001","state":"14","ischeck":"0","data":[
                  {"ftime":"2026-12-16 11:00:00","context":"客户拒签","status":"拒签","statusCode":"14","areaName":"上海"}
                ]}}
                """.trim();
        String sign = md5Upper(param + SALT);

        LogisticsCompany sf = company("SF", "shunfeng");
        when(companyMapper.selectByProviderCode("shunfeng")).thenReturn(List.of(sf));

        Shipment shipment = new Shipment();
        shipment.setId(5001L);
        shipment.setMerchantId(888L);
        shipment.setCompanyCode("SF");
        shipment.setWaybillNo("SF2001");
        when(shipmentMapper.selectByCompanyAndWaybillAcrossMerchants("SF", "SF2001")).thenReturn(List.of(shipment));

        AtomicReference<Long> capturedMerchant = new AtomicReference<>();
        Mockito.doAnswer(invocation -> {
            capturedMerchant.set(MerchantContext.get());
            return true;
        }).when(ingestionService).applyTrackResult(eq(5001L), any(TrackResult.class));

        Kuaidi100CallbackRspDTO rsp = service.handlePush(param, sign);

        assertThat(rsp.isResult()).isTrue();
        assertThat(rsp.getReturnCode()).isEqualTo("200");
        assertThat(rsp.getMessage()).isEqualTo("成功");
        assertThat(capturedMerchant.get()).isEqualTo(888L);
        assertThat(MerchantContext.get()).isNull();
        verify(notifyLogService).record("KUAIDI100_MOCK", "SF", "SF2001", param, true, "PROCESSED");
    }

    @Test
    void ambiguousPushAcrossProviderAliasesIsAcknowledgedWithoutDispatch() throws Exception {
        String param = """
                {"status":"polling","lastResult":{"com":"shunfeng","nu":"SF2002","state":"3","ischeck":"1","data":[]}}
                """.trim();
        when(companyMapper.selectByProviderCode("shunfeng"))
                .thenReturn(List.of(company("SF", "shunfeng"), company("SF2", "shunfeng")));
        when(shipmentMapper.selectByCompanyAndWaybillAcrossMerchants("SF", "SF2002"))
                .thenReturn(List.of(new Shipment()));
        when(shipmentMapper.selectByCompanyAndWaybillAcrossMerchants("SF2", "SF2002"))
                .thenReturn(List.of(new Shipment()));
        Kuaidi100CallbackRspDTO rsp = service.handlePush(param, md5Upper(param + SALT));
        assertThat(rsp).isEqualTo(Kuaidi100CallbackRspDTO.ok());
        verify(ingestionService, never()).applyTrackResult(any(), any());
        verify(notifyLogService).record("KUAIDI100_MOCK", "SF", "SF2002", param, true, "AMBIGUOUS");
    }

    @Test
    void validPushWithNoMatchingShipmentRecordsNotFoundAndReturnsOk() throws Exception {
        String param = """
                {"status":"polling","lastResult":{"com":"shunfeng","nu":"SF_UNKNOWN","state":"0","ischeck":"0","data":[]}}
                """.trim();
        String sign = md5Upper(param + SALT);
        when(companyMapper.selectByProviderCode("shunfeng")).thenReturn(List.of(company("SF", "shunfeng")));
        when(shipmentMapper.selectByCompanyAndWaybillAcrossMerchants("SF", "SF_UNKNOWN")).thenReturn(List.of());

        Kuaidi100CallbackRspDTO rsp = service.handlePush(param, sign);

        assertThat(rsp.isResult()).isTrue();
        assertThat(rsp.getReturnCode()).isEqualTo("200");
        verify(notifyLogService).record("KUAIDI100_MOCK", "SF", "SF_UNKNOWN", param, true, "NOT_FOUND");
        verify(ingestionService, never()).applyTrackResult(any(), any());
    }

    private static LogisticsCompany company(String code, String providerCode) {
        LogisticsCompany c = new LogisticsCompany();
        c.setCode(code);
        c.setProviderCode(providerCode);
        return c;
    }

    private static String md5Upper(String text) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().withUpperCase().formatHex(digest);
    }
}
