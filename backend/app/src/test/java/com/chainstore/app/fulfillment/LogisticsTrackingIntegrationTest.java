package com.chainstore.app.fulfillment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.LogisticsTracker;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentTraceApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.TrackNode;
import com.chainstore.fulfillment.api.TrackResult;
import com.chainstore.fulfillment.api.TrackSubscription;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.CreateReturnShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import com.chainstore.fulfillment.api.event.ShipmentSignedEvent;
import com.chainstore.fulfillment.service.ShipmentTrackSubscribeService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * F16-1 物流轨迹核心 MySQL/Redis 集成测试：
 * 订阅消费更新 track_subscribed 与幂等跳过、回调验签失败落日志、全量轨迹重复推送零重复入库、
 * 首次签收写 signed_at 与 shipment-signed outbox（重复签收不重发）、实时补查 refresh=true、多租户隔离。
 */
@Import(LogisticsTrackingIntegrationTest.FakeTrackerConfig.class)
class LogisticsTrackingIntegrationTest extends IntegrationTest {

    private static final long MERCHANT_A = 7601L;
    private static final long MERCHANT_B = 7602L;
    /** 与 application-test.yml 中 chainstore.logistics.kuaidi100.callback-salt 一致。 */
    private static final String TEST_SALT = "test-callback-salt-0123456789";

    static class FakeLogisticsTracker implements LogisticsTracker {
        final List<TrackSubscription> subscriptions = new CopyOnWriteArrayList<>();
        final Map<String, TrackResult> queryResults = new ConcurrentHashMap<>();
        final List<String> queriedWaybills = new CopyOnWriteArrayList<>();
        Runnable duringQuery;

        void reset() {
            subscriptions.clear();
            queryResults.clear();
            queriedWaybills.clear();
            duringQuery = null;
        }

        void stubQuery(String providerCode, String waybillNo, TrackResult result) {
            queryResults.put(providerCode + ":" + waybillNo, result);
        }

        @Override
        public void subscribe(TrackSubscription subscription) {
            subscriptions.add(subscription);
        }

        @Override
        public Optional<TrackResult> query(String providerCompanyCode, String waybillNo, String phone) {
            queriedWaybills.add(waybillNo);
            if (duringQuery != null) {
                duringQuery.run();
            }
            return Optional.ofNullable(queryResults.get(providerCompanyCode + ":" + waybillNo));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeTrackerConfig {
        @Bean
        @Primary
        FakeLogisticsTracker fakeLogisticsTracker() {
            return new FakeLogisticsTracker();
        }
    }

    @Autowired
    ShipmentApi shipmentApi;
    @Autowired
    ShipmentTraceApi shipmentTraceApi;
    @Autowired
    ShipmentTrackSubscribeService subscribeService;
    @Autowired
    FakeLogisticsTracker fakeTracker;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper jsonMapper;

    @BeforeEach
    void setUp() {
        ensureMerchant(MERCHANT_A);
        ensureMerchant(MERCHANT_B);
        fakeTracker.reset();
        jdbc.sql("DELETE FROM ful_shipment_trace WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
        jdbc.sql("DELETE FROM ful_shipment_item WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
        jdbc.sql("DELETE FROM ful_shipment WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
        jdbc.sql("DELETE FROM ful_track_notify_log WHERE waybill_no LIKE 'F16-%'").update();
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id IN (?, ?) AND topic IN (?, ?)")
                .params(MERCHANT_A, MERCHANT_B, ShipmentSignedEvent.TOPIC, ShipmentCreatedEvent.TOPIC).update();
    }

    @Test
    void returnOutboxSubscribesOnceAndSignedTraceDoesNotPublishDeliveryEvent() throws Exception {
        CreateReturnShipmentCmd cmd = CreateReturnShipmentCmd.builder()
                .shopOrderId(760_102L).afterSaleId(760_103L).companyCode("SF").waybillNo("F16-RET-001")
                .items(List.of(new ShipmentItemCmd(760_104L, 1))).build();
        ShipmentDTO shipment = MerchantContext.callAs(MERCHANT_A, () -> tx.execute(status ->
                shipmentApi.createReturnShipment(cmd)));
        String payload = jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(MERCHANT_A, ShipmentCreatedEvent.TOPIC).query(String.class).single();
        ShipmentCreatedEvent event = jsonMapper.readValue(payload, ShipmentCreatedEvent.class);
        assertThat(event.getShipmentType()).isEqualTo(ShipmentType.RETURN);
        assertThat(event.getShipmentId()).isEqualTo(shipment.getId());
        subscribeService.handleShipmentCreated(event);
        subscribeService.handleShipmentCreated(event);
        assertThat(fakeTracker.subscriptions).containsExactly(new TrackSubscription("shunfeng", "F16-RET-001", null));

        String param = """
                {"status":"shutdown","lastResult":{"com":"shunfeng","nu":"F16-RET-001","state":"301","ischeck":"1","data":[
                  {"ftime":"2026-12-16 16:45:00","context":"商户已签收","status":"本人签收","statusCode":"301","areaName":"上海"}
                ]}}
                """.trim();
        mvc.perform(post("/api/callback/v1/logistics/kuaidi100")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("param", param).param("sign", sign(param)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        MerchantContext.runAs(MERCHANT_A, () -> {
            ShipmentDTO saved = shipmentApi.findReturnShipment(760_102L, 760_103L).orElseThrow();
            assertThat(saved.getTrackSubscribed()).isTrue();
            assertThat(saved.getSignedAt()).isNotNull();
            assertThat(saved.getTrackState()).isEqualTo("301");
            assertThat(shipmentTraceApi.getTracesByShipmentId(saved.getId()).getTraces()).hasSize(1);
        });
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(MERCHANT_A, ShipmentSignedEvent.TOPIC).query(Integer.class).single()).isZero();
    }

    @Test
    void independentWaybillStillRefreshesWhenAnotherWaybillIsAmbiguous() {
        createShipment(MERCHANT_A, 760_501L, "SF", "F16-SHARED");
        createReturn("F16-SHARED");
        ShipmentDTO independent = createShipment(MERCHANT_A, 760_503L, "SF", "F16-INDEPENDENT");
        stubSigned("F16-INDEPENDENT");
        ShipmentTraceSummaryDTO summary = MerchantContext.callAs(MERCHANT_A, () ->
                shipmentTraceApi.refreshAndListTraces(independent.getId()));
        assertThat(summary.getSignedAt()).isNotNull();
        assertThat(summary.getTraces()).hasSize(1);
        assertThat(signedKeys()).containsExactly("shipment-signed:" + independent.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void overlappingReturnAndDeliveryCannotReceiveEachOthersPushOrRefresh(boolean returnFirst) throws Exception {
        String waybill = "F16-SHARED";
        ShipmentDTO returned = returnFirst ? createReturn(waybill) : null;
        ShipmentDTO delivery = createShipment(MERCHANT_A, 760_501L, "SF", waybill);
        if (!returnFirst) {
            returned = createReturn(waybill);
        }
        assertThat(createReturn(waybill).getId()).isEqualTo(returned.getId());
        stubSigned(waybill);
        String param = """
                {"status":"shutdown","lastResult":{"com":"shunfeng","nu":"F16-SHARED","state":"301","ischeck":"1","data":[
                  {"ftime":"2026-12-16 16:45:00","context":"收件人签收","status":"本人签收","statusCode":"301","areaName":"上海"}
                ]}}
                """.trim();
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/callback/v1/logistics/kuaidi100")
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .param("param", param).param("sign", sign(param)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true))
                    .andExpect(jsonPath("$.message").value("成功"));
        }
        assertThat(signedKeys()).isEmpty();
        assertNoSharedTrace(MERCHANT_A, delivery.getId());
        assertNoSharedTrace(MERCHANT_B, returned.getId());
        assertThat(fakeTracker.queriedWaybills).isEmpty();
        assertThat(signedKeys()).isEmpty();
        assertThat(jdbc.sql("SELECT process_result FROM ful_track_notify_log WHERE waybill_no = ?")
                .param(waybill).query(String.class).list()).containsExactly("AMBIGUOUS", "AMBIGUOUS");
    }

    @Test
    void refreshRechecksOwnershipAfterProviderCall() {
        String waybill = "F16-CHANGED";
        ShipmentDTO delivery = createShipment(MERCHANT_A, 760_504L, "SF", waybill);
        stubSigned(waybill);
        fakeTracker.duringQuery = () -> createReturn(waybill);
        ShipmentTraceSummaryDTO summary = MerchantContext.callAs(MERCHANT_A, () ->
                shipmentTraceApi.refreshAndListTraces(delivery.getId()));
        assertThat(fakeTracker.queriedWaybills).containsExactly(waybill);
        assertThat(summary.getTraces()).isEmpty();
        assertThat(summary.getSignedAt()).isNull();
        assertThat(signedKeys()).isEmpty();
    }

    private void assertNoSharedTrace(long merchantId, long shipmentId) throws Exception {
        mvc.perform(get("/api/merchant/v1/shipments/{id}/traces", shipmentId)
                        .param("refresh", "true").header("Authorization", merchantToken(merchantId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.traces").isEmpty())
                .andExpect(jsonPath("$.data.trackState").isEmpty())
                .andExpect(jsonPath("$.data.signedAt").isEmpty());
        ShipmentTraceSummaryDTO stored = MerchantContext.callAs(merchantId, () ->
                shipmentTraceApi.getTracesByShipmentId(shipmentId));
        assertThat(stored.getTraces()).isEmpty();
        assertThat(stored.getSignedAt()).isNull();
        assertThat(stored.getLastTrackAt()).isNull();
    }

    private List<String> signedKeys() {
        return jdbc.sql("SELECT msg_key FROM sys_mq_outbox WHERE merchant_id IN (?, ?) AND topic = ?")
                .params(MERCHANT_A, MERCHANT_B, ShipmentSignedEvent.TOPIC).query(String.class).list();
    }

    private ShipmentDTO createReturn(String waybill) {
        return MerchantContext.callAs(MERCHANT_B, () -> tx.execute(status ->
                shipmentApi.createReturnShipment(CreateReturnShipmentCmd.builder()
                        .shopOrderId(760_502L).afterSaleId(760_502_1L).companyCode("SF").waybillNo(waybill)
                        .items(List.of(new ShipmentItemCmd(760_502_2L, 1))).build())));
    }

    private void stubSigned(String waybill) {
        fakeTracker.stubQuery("shunfeng", waybill, new TrackResult("shunfeng", waybill, "301", true,
                List.of(new TrackNode(LocalDateTime.of(2026, 12, 16, 16, 45), "收件人签收", "301", "本人签收", "上海"))));
    }

    @Test
    void subscribeConsumerUpdatesTrackSubscribedAndSkipsIdempotently() {
        ShipmentDTO shipment = createShipment(MERCHANT_A, 760_101L, "SF", "F16-SUB-001");
        assertThat(shipment.getTrackSubscribed()).isFalse();

        ShipmentCreatedEvent event = ShipmentCreatedEvent.builder()
                .merchantId(MERCHANT_A)
                .shipmentId(shipment.getId())
                .shopOrderId(760_101L)
                .shipmentType(ShipmentType.DELIVERY)
                .companyCode("SF")
                .waybillNo("F16-SUB-001")
                .build();

        subscribeService.handleShipmentCreated(event);

        assertThat(fakeTracker.subscriptions)
                .containsExactly(new TrackSubscription("shunfeng", "F16-SUB-001", null));
        Boolean subscribed = jdbc.sql("SELECT track_subscribed FROM ful_shipment WHERE id = ?")
                .param(shipment.getId()).query(Boolean.class).single();
        assertThat(subscribed).isTrue();

        // 重复消费幂等跳过，不再调外部订阅接口
        subscribeService.handleShipmentCreated(event);
        assertThat(fakeTracker.subscriptions).hasSize(1);
    }

    @Test
    void callbackRejectsInvalidSignatureAndRecordsNotifyLog() throws Exception {
        ShipmentDTO shipment = createShipment(MERCHANT_A, 760_201L, "SF", "F16-BAD-SIGN-001");
        String param = """
                {"status":"polling","lastResult":{"com":"shunfeng","nu":"F16-BAD-SIGN-001","state":"0","ischeck":"0",
                "data":[{"ftime":"2026-12-16 09:00:00","context":"快件已揽收","status":"揽收","statusCode":"1"}]}}
                """.trim();

        mvc.perform(post("/api/callback/v1/logistics/kuaidi100")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("param", param)
                        .param("sign", "INVALID_SIGNATURE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(false))
                .andExpect(jsonPath("$.returnCode").value("400"))
                .andExpect(jsonPath("$.message").value("验签失败"));

        Long traceCount = jdbc.sql("SELECT COUNT(*) FROM ful_shipment_trace WHERE shipment_id = ?")
                .param(shipment.getId()).query(Long.class).single();
        assertThat(traceCount).isZero();

        Map<String, Object> logRow = jdbc.sql(
                        "SELECT provider, company_code, waybill_no, signature_valid, process_result FROM ful_track_notify_log WHERE waybill_no = ?")
                .param("F16-BAD-SIGN-001").query().singleRow();
        assertThat(logRow.get("provider")).isEqualTo("KUAIDI100_MOCK");
        assertThat(logRow.get("company_code")).isEqualTo("SF");
        assertThat(logRow.get("signature_valid")).isIn(Boolean.FALSE, 0);
        assertThat(logRow.get("process_result")).isEqualTo("INVALID_SIGNATURE");
    }

    @Test
    void repeatFullTracePushDeduplicatesAndFirstSignWritesSignedAtAndOutboxOnce() throws Exception {
        ShipmentDTO shipment = createShipment(MERCHANT_A, 760_301L, "SF", "F16-SIGN-001");

        String inTransitParam = """
                {"status":"polling","lastResult":{"com":"shunfeng","nu":"F16-SIGN-001","state":"0","ischeck":"0","data":[
                  {"ftime":"2026-12-16 10:00:00","context":"快件到达上海转运中心","status":"在途","statusCode":"0","areaName":"上海"},
                  {"ftime":"2026-12-16 08:30:00","context":"杭州网点已揽收","status":"揽收","statusCode":"1","areaName":"浙江,杭州市"}
                ]}}
                """.trim();

        // 连续两次推送相同全量轨迹，入库零重复
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/callback/v1/logistics/kuaidi100")
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .param("param", inTransitParam)
                            .param("sign", sign(inTransitParam)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result").value(true))
                    .andExpect(jsonPath("$.returnCode").value("200"));
        }

        Long countAfterInTransit = jdbc.sql("SELECT COUNT(*) FROM ful_shipment_trace WHERE shipment_id = ?")
                .param(shipment.getId()).query(Long.class).single();
        assertThat(countAfterInTransit).isEqualTo(2L);

        // 推送签收全量轨迹（包含历史 2 条 + 新增签收 1 条），连续推送 2 次验证签收事件只写 1 条 outbox
        String signedParam = """
                {"status":"shutdown","lastResult":{"com":"shunfeng","nu":"F16-SIGN-001","state":"301","ischeck":"1","data":[
                  {"ftime":"2026-12-16 16:45:00","context":"本人已签收，感谢使用顺丰","status":"本人签收","statusCode":"301","areaName":"上海,浦东新区"},
                  {"ftime":"2026-12-16 10:00:00","context":"快件到达上海转运中心","status":"在途","statusCode":"0","areaName":"上海"},
                  {"ftime":"2026-12-16 08:30:00","context":"杭州网点已揽收","status":"揽收","statusCode":"1","areaName":"浙江,杭州市"}
                ]}}
                """.trim();

        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/callback/v1/logistics/kuaidi100")
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                            .param("param", signedParam)
                            .param("sign", sign(signedParam)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result").value(true))
                    .andExpect(jsonPath("$.returnCode").value("200"));
        }

        Long countAfterSign = jdbc.sql("SELECT COUNT(*) FROM ful_shipment_trace WHERE shipment_id = ?")
                .param(shipment.getId()).query(Long.class).single();
        assertThat(countAfterSign).isEqualTo(3L);

        Map<String, Object> shipmentRow = jdbc.sql(
                        "SELECT track_state, track_state_name, signed_at FROM ful_shipment WHERE id = ?")
                .param(shipment.getId()).query().singleRow();
        assertThat(shipmentRow.get("track_state")).isEqualTo("301");
        assertThat(shipmentRow.get("track_state_name")).isEqualTo("本人签收");
        assertThat(shipmentRow.get("signed_at")).isNotNull();

        List<String> outboxKeys = jdbc.sql(
                        "SELECT msg_key FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(MERCHANT_A, ShipmentSignedEvent.TOPIC).query(String.class).list();
        assertThat(outboxKeys).containsExactly("shipment-signed:" + shipment.getId());
    }

    @Test
    void merchantQueryEndpointSupportsLiveRefreshAndEnforcesMerchantIsolation() throws Exception {
        ShipmentDTO shipmentA = createShipment(MERCHANT_A, 760_401L, "ZTO", "F16-REFRESH-001");
        fakeTracker.stubQuery("zhongtong", "F16-REFRESH-001", new TrackResult(
                "zhongtong",
                "F16-REFRESH-001",
                "14",
                false,
                new ArrayList<>(List.of(
                        new TrackNode(LocalDateTime.of(2026, 12, 16, 15, 0, 0), "收件人拒签", "14", "拒签", "上海市"),
                        new TrackNode(LocalDateTime.of(2026, 12, 16, 9, 0, 0), "网点已揽收", "1", "揽收", "苏州市")))));

        // 商户 A 传 refresh=true 触发实时补查并去重入库，返回按 trace_time DESC 排序
        mvc.perform(get("/api/merchant/v1/shipments/{id}/traces", shipmentA.getId())
                        .param("refresh", "true")
                        .header("Authorization", merchantToken(MERCHANT_A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.shipmentId").value(String.valueOf(shipmentA.getId())))
                .andExpect(jsonPath("$.data.companyCode").value("ZTO"))
                .andExpect(jsonPath("$.data.companyName").value("中通快递"))
                .andExpect(jsonPath("$.data.trackState").value("14"))
                .andExpect(jsonPath("$.data.trackBasicState").value("4"))
                .andExpect(jsonPath("$.data.trackStateName").value("拒签"))
                .andExpect(jsonPath("$.data.abnormal").value(true))
                .andExpect(jsonPath("$.data.traces.length()").value(2))
                .andExpect(jsonPath("$.data.traces[0].context").value("收件人拒签"))
                .andExpect(jsonPath("$.data.traces[1].context").value("网点已揽收"));

        // 商户 A 通过跨模块 API 也可读到相同轨迹
        ShipmentTraceSummaryDTO apiSummary = MerchantContext.callAs(
                MERCHANT_A, () -> shipmentTraceApi.getTracesByShipmentId(shipmentA.getId()));
        assertThat(apiSummary.getTraces()).hasSize(2);
        assertThat(apiSummary.getAbnormal()).isTrue();

        // 商户 B 访问商户 A 的包裹：按不存在（173003）处理，不泄露资源存在
        mvc.perform(get("/api/merchant/v1/shipments/{id}/traces", shipmentA.getId())
                        .header("Authorization", merchantToken(MERCHANT_B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(FulfillmentErrorCode.SHIPMENT_NOT_FOUND.code()));

        assertThatThrownBy(() -> MerchantContext.callAs(
                MERCHANT_B, () -> shipmentTraceApi.getTracesByShipmentId(shipmentA.getId())))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.SHIPMENT_NOT_FOUND);
    }

    private ShipmentDTO createShipment(long merchantId, long shopOrderId, String companyCode, String waybillNo) {
        return MerchantContext.callAs(merchantId, () -> tx.execute(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode(companyCode)
                        .waybillNo(waybillNo)
                        .shippedBy(1L)
                        .items(List.of(ShipmentItemCmd.builder().itemOrderId(shopOrderId * 10 + 1).quantity(1).build()))
                        .build())));
    }

    private static String sign(String param) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                    .digest((param + TEST_SALT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
