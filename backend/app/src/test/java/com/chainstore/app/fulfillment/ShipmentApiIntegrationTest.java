package com.chainstore.app.fulfillment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.CreateReturnShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.fulfillment.api.event.ShipmentCreatedEvent;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** 分包发货包裹核心契约 MySQL 集成测试：分包序号递增、明细聚合、物流公司校验与商户隔离。 */
class ShipmentApiIntegrationTest extends IntegrationTest {

    private static final long MERCHANT_A = 7501L;
    private static final long MERCHANT_B = 7502L;

    @Autowired
    ShipmentApi shipmentApi;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void cleanUp() {
        ensureMerchant(MERCHANT_A);
        ensureMerchant(MERCHANT_B);
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id IN (?, ?) AND topic = ?")
                .params(MERCHANT_A, MERCHANT_B, ShipmentCreatedEvent.TOPIC).update();
        jdbc.sql("DELETE FROM ful_shipment_item WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
        jdbc.sql("DELETE FROM ful_shipment WHERE merchant_id IN (?, ?)").params(MERCHANT_A, MERCHANT_B).update();
    }

    @Test
    void requiresMerchantContextAndMandatoryTransaction() {
        assertThatThrownBy(() -> shipmentApi.listByShopOrderId(750_100L))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> shipmentApi.sumShippedQtyByShopOrderId(750_100L))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);

        CreateDeliveryShipmentCmd cmd = CreateDeliveryShipmentCmd.builder()
                .shopOrderId(750_100L)
                .companyCode("SF")
                .waybillNo("SF0001")
                .shippedBy(1L)
                .items(List.of(ShipmentItemCmd.builder().itemOrderId(1001L).quantity(1).build()))
                .build();
        assertThatThrownBy(() -> MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.createDeliveryShipment(cmd)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void splitPackagesIncrementSeqAndAggregateShippedQuantitiesExcludingReturn() {
        long shopOrderId = 750_201L;
        long item1 = 750_201_1L;
        long item2 = 750_201_2L;

        ShipmentDTO pkg1 = MerchantContext.callAs(MERCHANT_A, () -> tx.execute(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode("SF")
                        .waybillNo("SF1000001")
                        .shippedBy(11L)
                        .items(List.of(
                                ShipmentItemCmd.builder().itemOrderId(item1).quantity(2).build(),
                                ShipmentItemCmd.builder().itemOrderId(item2).quantity(1).build()))
                        .build())));

        ShipmentDTO pkg2 = MerchantContext.callAs(MERCHANT_A, () -> tx.execute(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode("ZTO")
                        .waybillNo("ZTO2000002")
                        .shippedBy(12L)
                        .items(List.of(
                                ShipmentItemCmd.builder().itemOrderId(item1).quantity(3).build()))
                        .build())));

        ShipmentDTO first = registerReturn(MERCHANT_A, returnCmd(shopOrderId, 99001L, item1));
        ShipmentDTO second = registerReturn(MERCHANT_A, returnCmd(shopOrderId, 99002L, item1));
        assertThat(first.getPackageSeq()).isEqualTo(1);
        assertThat(second.getPackageSeq()).isEqualTo(2);
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.findReturnShipment(shopOrderId, 99002L)))
                .get().extracting(ShipmentDTO::getId).isEqualTo(second.getId());

        assertThat(pkg1.getPackageSeq()).isEqualTo(1);
        assertThat(pkg1.getCompanyName()).isEqualTo("顺丰速运");
        assertThat(pkg2.getPackageSeq()).isEqualTo(2);
        assertThat(pkg2.getCompanyName()).isEqualTo("中通快递");

        List<ShipmentDTO> listed = MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.listByShopOrderId(shopOrderId));
        assertThat(listed).hasSize(4);
        assertThat(listed.stream().filter(s -> s.getShipmentType() == ShipmentType.DELIVERY).toList())
                .extracting(ShipmentDTO::getPackageSeq)
                .containsExactly(1, 2);

        Map<Long, Integer> shippedQty = MerchantContext.callAs(
                MERCHANT_A, () -> shipmentApi.sumShippedQtyByShopOrderId(shopOrderId));
        assertThat(shippedQty).containsExactlyInAnyOrderEntriesOf(Map.of(item1, 5, item2, 1));
    }

    private CreateReturnShipmentCmd returnCmd(long shopId, long afterSaleId, long itemId) {
        return CreateReturnShipmentCmd.builder()
                .shopOrderId(shopId).afterSaleId(afterSaleId).companyCode("SF").waybillNo(" RET-" + afterSaleId + " ")
                .shippedBy(11L).items(List.of(new ShipmentItemCmd(itemId, 1))).build();
    }

    private ShipmentDTO registerReturn(long merchantId, CreateReturnShipmentCmd cmd) {
        return MerchantContext.callAs(merchantId, () -> tx.execute(status -> shipmentApi.createReturnShipment(cmd)));
    }

    @Test
    void returnRequiresTransactionAndRollsBackItemsAndOutbox() {
        CreateReturnShipmentCmd cmd = returnCmd(750_601L, 99003L, 81L);
        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> shipmentApi.createReturnShipment(cmd)))
                .isInstanceOf(IllegalTransactionStateException.class);
        MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status -> {
            ShipmentDTO saved = shipmentApi.createReturnShipment(cmd);
            assertThat(saved.getItems()).hasSize(1);
            assertThat(shipmentApi.findReturnShipment(750_601L, 99003L)).isPresent();
            status.setRollbackOnly();
        }));
        assertThat(MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.findReturnShipment(750_601L, 99003L))).isEmpty();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_shipment_item WHERE merchant_id = ?")
                .param(MERCHANT_A).query(Integer.class).single()).isZero();
        assertThat(createdKeys()).isEmpty();
    }

    private List<String> createdKeys() {
        return jdbc.sql("SELECT msg_key FROM sys_mq_outbox WHERE merchant_id = ? AND topic = ?")
                .params(MERCHANT_A, ShipmentCreatedEvent.TOPIC).query(String.class).list();
    }

    @Test
    void returnIsScopedToMerchantShopAndAfterSaleAndRejectsConflictingReplays() {
        CreateReturnShipmentCmd cmd = returnCmd(750_602L, 99004L, 82L);
        ShipmentDTO saved = registerReturn(MERCHANT_A, cmd);
        assertThat(saved.getWaybillNo()).isEqualTo("RET-99004");
        assertThat(saved.getAfterSaleId()).isEqualTo(99004L);
        assertThat(MerchantContext.callAs(MERCHANT_B, () -> shipmentApi.findReturnShipment(750_602L, 99004L))).isEmpty();
        assertThat(MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.findReturnShipment(750_603L, 99004L))).isEmpty();
        assertThat(MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.findReturnShipment(750_602L, 99005L))).isEmpty();
        assertThatThrownBy(() -> registerReturn(MERCHANT_A, returnCmd(750_603L, 99004L, 82L)))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.SHIPMENT_NOT_FOUND));
        assertThatThrownBy(() -> registerReturn(MERCHANT_A, returnCmd(750_602L, 99004L, 83L)))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.RETURN_SHIPMENT_CONFLICT));
        cmd.setAfterSaleId(99005L);
        assertThatThrownBy(() -> registerReturn(MERCHANT_A, cmd))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.RETURN_SHIPMENT_CONFLICT));
        cmd.setAfterSaleId(99004L);
        cmd.setWaybillNo("OTHER");
        assertThatThrownBy(() -> registerReturn(MERCHANT_A, cmd))
                .isInstanceOfSatisfying(BizException.class, ex ->
                        assertThat(ex.errorCode()).isEqualTo(FulfillmentErrorCode.RETURN_SHIPMENT_CONFLICT));
        assertThat(registerReturn(MERCHANT_B, cmd).getId()).isNotEqualTo(saved.getId());
        assertThat(registerReturn(MERCHANT_A, returnCmd(750_602L, 99004L, 82L)).getId()).isEqualTo(saved.getId());
        assertThat(createdKeys()).containsExactly("shipment-created:" + saved.getId());
    }

    @Test
    void concurrentRetriesWithCallerLockReusePackageEvenAfterSnapshotRead() throws Exception {
        CreateReturnShipmentCmd cmd = returnCmd(750_604L, 99006L, 84L);
        ShipmentDTO delivery = MerchantContext.callAs(MERCHANT_A, () -> tx.execute(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder().shopOrderId(cmd.getShopOrderId())
                        .companyCode("SF").waybillNo("SF604").items(cmd.getItems()).build())));
        CyclicBarrier ready = new CyclicBarrier(2);
        Callable<Long> register = () -> MerchantContext.callAs(MERCHANT_A, () -> tx.execute(status -> {
            assertThat(shipmentApi.findReturnShipment(750_604L, 99006L)).isEmpty();
            try {
                ready.await(5, TimeUnit.SECONDS);
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
            jdbc.sql("SELECT id FROM ful_shipment WHERE id = ? FOR UPDATE")
                    .param(delivery.getId()).query(Long.class).single();
            return shipmentApi.createReturnShipment(cmd).getId();
        }));
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(register);
            var second = executor.submit(register);
            Long shipmentId = first.get(15, TimeUnit.SECONDS);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(shipmentId);
            assertThat(createdKeys()).containsExactly("shipment-created:" + shipmentId);
            assertThat(MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.listByShopOrderId(750_604L))).hasSize(2);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsDisabledOrMissingLogisticsCompanyEmptyItemsAndInvalidQuantity() {
        long shopOrderId = 750_301L;

        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode("NOT_EXIST")
                        .waybillNo("WB001")
                        .items(List.of(ShipmentItemCmd.builder().itemOrderId(1L).quantity(1).build()))
                        .build()))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);

        // 临时停用 DBKD 验证停用物流公司被拒
        jdbc.sql("UPDATE ful_logistics_company SET enabled = 0 WHERE code = 'DBKD'").update();
        try {
            assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                    shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                            .shopOrderId(shopOrderId)
                            .companyCode("DBKD")
                            .waybillNo("DB001")
                            .items(List.of(ShipmentItemCmd.builder().itemOrderId(1L).quantity(1).build()))
                            .build()))))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).errorCode())
                    .isEqualTo(FulfillmentErrorCode.LOGISTICS_COMPANY_INVALID);
        } finally {
            jdbc.sql("UPDATE ful_logistics_company SET enabled = 1 WHERE code = 'DBKD'").update();
        }

        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode("SF")
                        .waybillNo("SF002")
                        .items(List.of())
                        .build()))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.SHIPMENT_ITEMS_EMPTY);

        assertThatThrownBy(() -> MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode("SF")
                        .waybillNo("SF003")
                        .items(List.of(ShipmentItemCmd.builder().itemOrderId(1L).quantity(-1).build()))
                        .build()))))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.SHIPMENT_QUANTITY_INVALID);
    }

    @Test
    void shipmentsAreStrictlyIsolatedAcrossMerchants() {
        long shopOrderId = 750_401L;
        MerchantContext.runAs(MERCHANT_A, () -> tx.executeWithoutResult(status ->
                shipmentApi.createDeliveryShipment(CreateDeliveryShipmentCmd.builder()
                        .shopOrderId(shopOrderId)
                        .companyCode("SF")
                        .waybillNo("SF-ISO-A")
                        .shippedBy(1L)
                        .items(List.of(ShipmentItemCmd.builder().itemOrderId(9001L).quantity(4).build()))
                        .build())));

        assertThat(MerchantContext.callAs(MERCHANT_B, () -> shipmentApi.listByShopOrderId(shopOrderId))).isEmpty();
        assertThat(MerchantContext.callAs(MERCHANT_B, () -> shipmentApi.sumShippedQtyByShopOrderId(shopOrderId))).isEmpty();
    }
}
