package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.api.OrderErrorCode.QUOTE_INVALID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.service.CheckoutItemSnapshotService;
import com.chainstore.product.api.dto.SellableSku;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OrderCreationWriterServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-16T12:00:00");
    private static final PricingAmounts VALID = new PricingAmounts(2, 200L, 20L, 10L, 5, 5L, 0L, 165L);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final OrderAddressMapper addresses = mock(OrderAddressMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final CheckoutItemSnapshotService snapshots = mock(CheckoutItemSnapshotService.class);
    private final OrderCreationWriterServiceImpl writer = new OrderCreationWriterServiceImpl(orders, addresses,
            logs, snapshots, mock(SnowflakeIdGenerator.class), mock(OrderNoGenerator.class));

    @Test
    void rejectsInconsistentLinesEvenWhenTotalsMatch() {
        for (var line : List.of(
                new PricingAmounts(1, 200L, 20L, 10L, 5, 5L, 0L, 165L),
                new PricingAmounts(2, 201L, 20L, 10L, 5, 5L, 0L, 166L),
                new PricingAmounts(2, 200L, 20L, 10L, 5, 5L, 0L, 164L),
                new PricingAmounts(2, 200L, -1L, 31L, 5, 5L, 0L, 165L),
                new PricingAmounts(2, 200L, 20L, 10L, -1, 5L, 0L, 165L),
                new PricingAmounts(2, 200L, 20L, 10L, 5, 5L, 1L, 165L),
                new PricingAmounts(2, 200L, 20L, 10L, 5, null, 0L, 165L))) {
            rejects(creation(List.of(line), line), QUOTE_INVALID);
        }
        verifyNoInteractions(orders, logs, addresses, snapshots);
    }

    @Test
    void checksLineCountSeparateDiscountsPointsQuantityAndOverflow() {
        rejects(creation(List.of(), VALID), QUOTE_INVALID);
        for (var total : List.of(
                new PricingAmounts(1, 200L, 20L, 10L, 5, 5L, 0L, 165L),
                new PricingAmounts(2, 200L, 10L, 20L, 5, 5L, 0L, 165L),
                new PricingAmounts(2, 200L, 20L, 10L, 6, 5L, 0L, 165L),
                new PricingAmounts(2, 200L, 20L, 10L, 5, 5L, 1L, 165L),
                new PricingAmounts(2, 200L, 20L, 10L, 5, 5L, Long.MAX_VALUE, 0L))) {
            rejects(creation(List.of(VALID), total), QUOTE_INVALID);
        }
        var overflow = creation(List.of(VALID), VALID);
        overflow.getCheckout().getItems().getFirst().getSku().setPrice(Long.MAX_VALUE);
        rejects(overflow, QUOTE_INVALID);
        verifyNoInteractions(orders, logs, addresses, snapshots);
    }

    @Test
    void rejectsOverflowWhenSummingQuantitiesAcrossValidLines() {
        var creation = creation(List.of(VALID), VALID);
        var sku = creation.getCheckout().getItems().getFirst().getSku();
        long goods = 100L * Integer.MAX_VALUE;
        var maximum = new PricingAmounts(Integer.MAX_VALUE, goods, 0L, 0L, 0, 0L, 0L, goods);
        var checkout = CheckoutBO.builder().stockLocationId(8L)
                .items(List.of(new CheckoutItemBO(null, sku, Integer.MAX_VALUE, List.of()),
                        creation.getCheckout().getItems().getFirst()))
                .quote(new OrderQuoteBO(List.of(maximum, VALID), VALID, List.of(), null, "{}")).build();
        rejects(creation.toBuilder().checkout(checkout).build(), QUOTE_INVALID);
        verifyNoInteractions(orders, logs, addresses, snapshots);
    }

    @Test
    void requiresFulfillmentAndPreallocatedReferences() {
        var creation = creation(List.of(VALID), VALID);
        rejects(creation.toBuilder().shippingAddress(null).build(), OrderErrorCode.SHIPPING_ADDRESS_REQUIRED);
        rejects(creation.toBuilder().fulfillmentType(OrderFulfillmentType.PICKUP).build(),
                OrderErrorCode.PICKUP_SLOT_REQUIRED);
        rejects(creation.toBuilder().shopOrderId(creation.getPayOrderId()).build(), ORDER_STATUS_CONFLICT);
        rejects(creation.toBuilder().expiredAt(NOW).build(), ORDER_STATUS_CONFLICT);
        rejects(creation.toBuilder().checkout(CheckoutBO.builder().stockLocationId(8L)
                .fulfillmentConflict(true).build()).build(), OrderErrorCode.FULFILLMENT_CONFLICT);
        verifyNoInteractions(orders, logs, addresses, snapshots);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void requiresExactlyOneRowAtEachWrite(int rows) {
        var creation = creation(List.of(VALID), VALID);
        when(orders.insertPayOrder(any())).thenReturn(rows, 1);
        when(logs.insertPayLog(any())).thenReturn(rows, 1);
        when(orders.insertShopOrder(any())).thenReturn(rows, 1);
        when(logs.insertShopLog(any(), eq(8L))).thenReturn(rows, 1);
        when(orders.insertItemOrder(any())).thenReturn(rows, 1);
        when(logs.insertItemLog(any(), eq(8L))).thenReturn(rows, 1);
        when(addresses.insertShopAddress(any(), eq(8L))).thenReturn(rows, 1);
        for (int step = 0; step < 7; step++) {
            rejects(creation, ORDER_STATUS_CONFLICT);
        }
        MerchantContext.runAs(9L, () -> writer.write(creation));
    }

    private void rejects(OrderCreationBO creation, OrderErrorCode code) {
        assertThatThrownBy(() -> MerchantContext.runAs(9L, () -> writer.write(creation)))
                .isInstanceOfSatisfying(BizException.class, failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private OrderCreationBO creation(List<PricingAmounts> lines, PricingAmounts total) {
        var sku = SellableSku.builder().productId(1L).skuId(2L).hqProductId(3L).hqSkuId(4L).price(100L).build();
        var checkout = CheckoutBO.builder().stockLocationId(8L)
                .items(List.of(new CheckoutItemBO(null, sku, 2, List.of())))
                .quote(new OrderQuoteBO(lines, total, List.of(), null, "{}")).build();
        return OrderCreationBO.builder().payOrderId(1L).shopOrderId(2L).payOrderNo("202612161200000001")
                .shopOrderNo("202612161200000002").storeId(8L).customerId(3L).memberId(4L)
                .createdAt(NOW).expiredAt(NOW.plusMinutes(30)).fulfillmentType(OrderFulfillmentType.EXPRESS)
                .shippingAddress(CustomerAddressSnapshotDTO.builder().build()).checkout(checkout).build();
    }
}
