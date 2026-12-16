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
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import java.util.List;
import java.util.Map;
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

        // 模拟一条 RETURN 退货寄回包裹，验证 sumShippedQtyByShopOrderId 只聚合 DELIVERY
        jdbc.sql("""
                INSERT INTO ful_shipment (id, merchant_id, shop_order_id, shipment_type, after_sale_id, package_seq,
                    company_code, waybill_no, shipped_by, shipped_at, track_subscribed, created_at, updated_at)
                VALUES (7509991, ?, ?, 'RETURN', 99001, 1, 'SF', 'SF-RET-001', 11, NOW(3), 0, NOW(3), NOW(3))
                """).params(MERCHANT_A, shopOrderId).update();
        jdbc.sql("""
                INSERT INTO ful_shipment_item (id, merchant_id, shipment_id, item_order_id, quantity, created_at, updated_at)
                VALUES (7509992, ?, 7509991, ?, 1, NOW(3), NOW(3))
                """).params(MERCHANT_A, item1).update();

        assertThat(pkg1.getPackageSeq()).isEqualTo(1);
        assertThat(pkg1.getCompanyName()).isEqualTo("顺丰速运");
        assertThat(pkg2.getPackageSeq()).isEqualTo(2);
        assertThat(pkg2.getCompanyName()).isEqualTo("中通快递");

        List<ShipmentDTO> listed = MerchantContext.callAs(MERCHANT_A, () -> shipmentApi.listByShopOrderId(shopOrderId));
        assertThat(listed).hasSize(3);
        assertThat(listed.stream().filter(s -> s.getShipmentType() == ShipmentType.DELIVERY).toList())
                .extracting(ShipmentDTO::getPackageSeq)
                .containsExactly(1, 2);

        Map<Long, Integer> shippedQty = MerchantContext.callAs(
                MERCHANT_A, () -> shipmentApi.sumShippedQtyByShopOrderId(shopOrderId));
        assertThat(shippedQty).containsExactlyInAnyOrderEntriesOf(Map.of(item1, 5, item2, 1));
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
