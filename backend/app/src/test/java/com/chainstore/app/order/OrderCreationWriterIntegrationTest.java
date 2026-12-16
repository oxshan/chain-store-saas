package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.enums.OrderFulfillmentType.EXPRESS;
import static com.chainstore.order.enums.OrderFulfillmentType.PICKUP;
import static com.chainstore.order.enums.OrderLevel.ITEM;
import static com.chainstore.order.enums.OrderLevel.PAY;
import static com.chainstore.order.enums.OrderLevel.SHOP;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderCreationWriterService;
import com.chainstore.order.service.impl.PricingAmounts;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.dto.SellableSku;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Timeout(40)
class OrderCreationWriterIntegrationTest extends IntegrationTest {

    private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-16T12:00:00.123");
    private static final long STORE = 100L;
    private static final long HQ = 101L;
    private static final AtomicLong MERCHANTS = new AtomicLong(11800000L);
    private static final String PROMOTION = """
            {"fullReductions":[{"activityId":"81","discountAmount":30}],"fullReductionAmount":30,
             "memberCouponId":"82","couponAmount":15}
            """;
    private final long merchant = MERCHANTS.incrementAndGet();
    @Autowired OrderCreationWriterService writer;
    @Autowired OrderPayApi payments;
    @Autowired OrderMapper orders;
    @Autowired OrderAddressMapper addresses;
    @Autowired OrderOperateLogMapper logs;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired TransactionTemplate transactions;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void cleanPaymentEvent() {
        jdbc.sql("DELETE FROM sys_mq_outbox WHERE merchant_id = ? AND topic = 'order-paid'").param(merchant).update();
    }

    @Test
    void persistsExpressHierarchyDiscountsAddressAndLogsWithTenantAndLocationIsolation() {
        var creation = express();
        runAs(merchant, () -> {
            write(creation);
            var pay = orders.selectPayOrderById(creation.getPayOrderId());
            var shop = orders.selectShopOrderById(creation.getShopOrderId(), STORE);
            assertThat(pay.getLevel()).isEqualTo(PAY);
            assertThat(pay.getOrderNo()).isEqualTo(creation.getPayOrderNo());
            assertThat(pay.getPlatformType()).isEqualTo("H5");
            assertThat(pay.getLocationId()).isNull();
            assertThat(pay.getPromotionDetail()).isNull();
            assertThat(shop.getLevel()).isEqualTo(SHOP);
            assertThat(shop.getOrderNo()).isEqualTo(creation.getShopOrderNo());
            assertThat(shop.getParentOrderId()).isEqualTo(pay.getId());
            assertThat(shop.getPayOrderId()).isEqualTo(pay.getId());
            assertThat(shop.getPickupLocationId()).isNull();
            assertThat(shop.getExpectedShipDate()).isEqualTo(NOW.toLocalDate().plusDays(1));
            assertThat(shop.getBuyerRemark()).isEqualTo("请轻放");
            assertThat(json.readTree(shop.getPromotionDetail())).isEqualTo(json.readTree(PROMOTION));
            for (Order summary : List.of(pay, shop)) {
                assertThat(summary.getExpiredAt()).isEqualTo(creation.getExpiredAt());
                assertAmounts(summary, 3, 300, 45, 10, 5, 275);
                assertThat(summary.getFreightAmount()).isEqualTo(25L);
            }
            assertCreated(pay, logs.selectPayLogs(pay.getId()));
            assertCreated(shop, logs.selectShopLogs(shop.getId(), STORE));
            assertThat(addresses.selectShopAddresses(shop.getId(), STORE)).singleElement().satisfies(address -> {
                assertThat(address.getAddressType()).isEqualTo("SHIP_TO");
                assertThat(address.getCreatedAt()).isEqualTo(NOW);
                assertThat(address).usingRecursiveComparison().comparingOnlyFields("name", "phone", "provinceCode",
                        "cityCode", "districtCode", "province", "city", "district", "detail")
                        .isEqualTo(creation.getShippingAddress());
            });
            var items = orders.selectItemsByShopId(shop.getId(), STORE);
            assertThat(items).hasSize(2);
            assertAmounts(items.getFirst(), 2, 200, 30, 6, 3, 167);
            assertAmounts(items.getLast(), 1, 100, 15, 4, 2, 83);
            assertThat(items).extracting(Order::getOrderNo).doesNotHaveDuplicates()
                    .doesNotContain(pay.getOrderNo(), shop.getOrderNo()).allMatch(number -> number.matches("\\d{18}"));
            for (int index = 0; index < items.size(); index++) {
                var item = items.get(index);
                assertThat(item.getLevel()).isEqualTo(ITEM);
                assertThat(item.getParentOrderId()).isEqualTo(shop.getId());
                assertThat(item.getPayOrderId()).isEqualTo(pay.getId());
                assertThat(item.getProductId()).isEqualTo(10L + index);
                assertThat(item.getSkuId()).isEqualTo(20L + index);
                assertThat(item.getHqProductId()).isEqualTo(30L + index);
                assertThat(item.getHqSkuId()).isEqualTo(40L + index);
                assertThat(item.getExpiredAt()).isNull();
                assertThat(item.getFreightAmount()).isNull();
                assertThat(item.getFulfillmentType()).isEqualTo("EXPRESS");
                assertCreated(item, logs.selectItemLogs(item.getId(), STORE));
                var snapshot = snapshots.selectById(item.getSnapshotId());
                assertThat(snapshot.getTitle()).isEqualTo("蛋糕" + index);
                assertThat(snapshot.getPrice()).isEqualTo(100L);
                assertThat(json.readTree(snapshot.getSpecJson()).get("尺寸").asString()).isEqualTo("6寸");
            }
            var next = express();
            write(next);
            assertThat(orders.selectItemsByShopId(next.getShopOrderId(), STORE)).extracting(Order::getSnapshotId)
                    .containsExactlyElementsOf(items.stream().map(Order::getSnapshotId).toList());
            assertHidden(shop, items.getFirst(), HQ);
            runAs(MERCHANTS.incrementAndGet(), () -> {
                assertThat(orders.selectPayOrderById(pay.getId())).isNull();
                assertThat(logs.selectPayLogs(pay.getId())).isEmpty();
                assertHidden(shop, items.getFirst(), STORE);
                assertThat(snapshots.selectById(items.getFirst().getSnapshotId())).isNull();
                assertThat(snapshots.deleteById(items.getFirst().getSnapshotId())).isZero();
                shop.setStatus(PAID);
                assertThat(orders.updateShopStatus(shop, CREATED)).isZero();
            });
            assertThat(orders.selectShopOrderById(shop.getId(), STORE).getStatus()).isEqualTo(CREATED);
            assertThat(snapshots.selectById(items.getFirst().getSnapshotId())).isNotNull();
        });
    }

    @Test
    void sharedStockPickupStaysCreatedUntilOuterTransactionConfirmsZeroPayment() {
        var line = new PricingAmounts(1, 100L, 0L, 0L, 200, 100L, 0L, 0L);
        var quote = new OrderQuoteBO(List.of(line), line, List.of(), null,
                "{\"fullReductions\":[],\"fullReductionAmount\":0,\"memberCouponId\":null,\"couponAmount\":0}");
        var checkout = CheckoutBO.builder().stockLocationId(HQ).earliestPickupTime(NOW.plusDays(1))
                .items(List.of(item(0, 1, true))).quote(quote).build();
        var creation = base().fulfillmentType(PICKUP).pickupDate(NOW.toLocalDate().plusDays(1))
                .pickupSlotStart(LocalTime.of(14, 0)).pickupSlotEnd(LocalTime.of(15, 0)).checkout(checkout).build();
        runAs(merchant, () -> {
            transactions.executeWithoutResult(status -> {
                writer.write(creation);
                var shop = orders.selectShopOrderById(creation.getShopOrderId(), HQ);
                assertThat(shop.getPickupLocationId()).isEqualTo(STORE);
                assertThat(shop.getPickupDate()).isEqualTo(creation.getPickupDate());
                assertThat(shop.getPickupSlotStart()).isEqualTo(creation.getPickupSlotStart());
                assertThat(shop.getPickupSlotEnd()).isEqualTo(creation.getPickupSlotEnd());
                assertThat(shop.getExpectedShipDate()).isNull();
                assertThat(shop.getPayAmount()).isZero();
                assertThat(shop.getStatus()).isEqualTo(CREATED);
                assertThat(addresses.selectShopAddresses(shop.getId(), HQ)).isEmpty();
                var item = orders.selectItemsByShopId(shop.getId(), HQ).getFirst();
                assertThat(item.getSkuId()).isEqualTo(item.getHqSkuId());
                assertThat(item.getProductId()).isEqualTo(item.getHqProductId());
                assertThat(item.getFulfillmentType()).isEqualTo("PICKUP");
                assertHidden(shop, item, STORE);
                assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_mq_outbox WHERE msg_key IN (?, ?)")
                        .params("order-paid:" + creation.getPayOrderNo(), "order-unpaid-timeout:" + creation.getPayOrderNo())
                        .query(Long.class).single()).isZero();
                payments.markPaid(creation.getPayOrderId(), NOW, null);
            });
            assertThat(orders.selectPayOrderById(creation.getPayOrderId()).getStatus()).isEqualTo(PAID);
            assertThat(orders.selectShopOrderById(creation.getShopOrderId(), HQ).getStatus()).isEqualTo(PAID);
            assertThat(orders.selectItemsByShopId(creation.getShopOrderId(), HQ)).extracting(Order::getStatus)
                    .containsExactly(PAID);
        });
    }

    @Test
    void refusesMissingTransactionOrMerchantAndRollsBackOnSecondSnapshotFailure() {
        var creation = express();
        assertThatThrownBy(() -> write(creation)).isInstanceOf(MissingMerchantContextException.class);
        runAs(merchant, () -> {
            assertThatThrownBy(() -> writer.write(creation)).isInstanceOf(IllegalTransactionStateException.class);
            creation.getCheckout().getItems().getLast().getSku().setSpec(null);
            assertThatThrownBy(() -> write(creation)).isInstanceOfSatisfying(BizException.class,
                    failure -> assertThat(failure.errorCode()).isEqualTo(ProductErrorCode.PRODUCT_UNAVAILABLE));
            assertRolledBack(creation);
        });
    }

    @Test
    void outerFailureAlsoRollsBackAddressAndSnapshots() {
        var creation = express();
        runAs(merchant, () -> {
            transactions.executeWithoutResult(status -> {
                writer.write(creation);
                assertThat(addresses.selectShopAddresses(creation.getShopOrderId(), STORE)).hasSize(1);
                status.setRollbackOnly();
            });
            assertRolledBack(creation);
        });
    }

    @Test
    void concurrentReuseOfPreallocatedIdentifiersCreatesOnlyOneHierarchy() throws Exception {
        var creation = express();
        var barrier = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        Callable<Boolean> submit = () -> {
            barrier.await(5, SECONDS);
            try {
                runAs(merchant, () -> write(creation));
                return true;
            } catch (BizException failure) {
                assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.ORDER_STATUS_CONFLICT);
                return false;
            }
        };
        try {
            var first = executor.submit(submit);
            var second = executor.submit(submit);
            assertThat(List.of(first.get(15, SECONDS), second.get(15, SECONDS))).containsExactlyInAnyOrder(true, false);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, SECONDS)).isTrue();
        }
        runAs(merchant, () -> {
            assertThat(orders.selectShopOrdersByPayId(creation.getPayOrderId())).hasSize(1);
            assertThat(orders.selectItemsByShopId(creation.getShopOrderId(), STORE)).hasSize(2);
            assertThat(logs.selectPayLogs(creation.getPayOrderId())).hasSize(1);
        });
    }

    private void assertRolledBack(OrderCreationBO creation) {
        assertThat(orders.selectPayOrderById(creation.getPayOrderId())).isNull();
        assertThat(orders.selectShopOrderById(creation.getShopOrderId(), STORE)).isNull();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order WHERE merchant_id = ? AND level = 'ITEM'")
                .param(merchant).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_address WHERE merchant_id = ?")
                .param(merchant).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_item_snapshot WHERE merchant_id = ?")
                .param(merchant).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ord_order_operate_log WHERE merchant_id = ?")
                .param(merchant).query(Long.class).single()).isZero();
    }

    private void assertHidden(Order shop, Order item, long location) {
        assertThat(orders.selectShopOrderById(shop.getId(), location)).isNull();
        assertThat(orders.selectItemOrderById(item.getId(), location)).isNull();
        assertThat(orders.selectItemsByShopId(shop.getId(), location)).isEmpty();
        assertThat(addresses.selectShopAddresses(shop.getId(), location)).isEmpty();
        assertThat(logs.selectShopLogs(shop.getId(), location)).isEmpty();
        assertThat(logs.selectItemLogs(item.getId(), location)).isEmpty();
    }

    private void assertCreated(Order order, List<OrderOperateLog> history) {
        assertThat(order.getStatus()).isEqualTo(CREATED);
        assertThat(order.getCustomerId()).isEqualTo(51L);
        assertThat(order.getMemberId()).isEqualTo(52L);
        assertThat(order.getCreatedAt()).isEqualTo(NOW);
        assertThat(history).singleElement().satisfies(log -> {
            assertThat(log.getLevel()).isEqualTo(order.getLevel());
            assertThat(log.getOrderId()).isEqualTo(order.getId());
            assertThat(log.getOperatorId()).isEqualTo(order.getCustomerId());
            assertThat(log.getOperatorType()).isEqualTo("CUSTOMER");
            assertThat(log.getOperateType()).isEqualTo("STATUS_CHANGE");
            assertThat(log.getFromContent()).isNull();
            assertThat(json.readTree(log.getToContent()).get("status").asString()).isEqualTo("CREATED");
            assertThat(log.getCreatedAt()).isEqualTo(NOW);
        });
    }

    private void assertAmounts(Order order, int quantity, long goods, long promotion, int used, long points, long pay) {
        assertThat(order.getQuantity()).isEqualTo(quantity);
        assertThat(order.getGoodsAmount()).isEqualTo(goods);
        assertThat(order.getPromotionAmount()).isEqualTo(promotion);
        assertThat(order.getPointsUsed()).isEqualTo(used);
        assertThat(order.getPointsAmount()).isEqualTo(points);
        assertThat(order.getPayAmount()).isEqualTo(pay);
    }

    private void write(OrderCreationBO creation) {
        transactions.executeWithoutResult(status -> writer.write(creation));
    }

    private OrderCreationBO.OrderCreationBOBuilder base() {
        return OrderCreationBO.builder().payOrderId(ids.nextId()).shopOrderId(ids.nextId())
                .payOrderNo(numbers.next()).shopOrderNo(numbers.next()).customerId(51L).memberId(52L)
                .storeId(STORE).createdAt(NOW).expiredAt(NOW.plusMinutes(30));
    }

    private OrderCreationBO express() {
        var lines = List.of(new PricingAmounts(2, 200L, 20L, 10L, 6, 3L, 0L, 167L),
                new PricingAmounts(1, 100L, 10L, 5L, 4, 2L, 0L, 83L));
        var totals = new PricingAmounts(3, 300L, 30L, 15L, 10, 5L, 25L, 275L);
        var checkout = CheckoutBO.builder().stockLocationId(STORE).expectedShipDate(NOW.toLocalDate().plusDays(1))
                .items(List.of(item(0, 2, false), item(1, 1, false)))
                .quote(new OrderQuoteBO(lines, totals, List.of(), null, PROMOTION)).build();
        var address = CustomerAddressSnapshotDTO.builder().name("收件人").phone("13800000000")
                .provinceCode("330000").cityCode("330100").districtCode("330106")
                .province("浙江省").city("杭州市").district("西湖区").detail("测试路 8 号").build();
        return base().fulfillmentType(EXPRESS).checkout(checkout).shippingAddress(address).buyerRemark("请轻放").build();
    }

    private CheckoutItemBO item(int index, int quantity, boolean shared) {
        var sku = SellableSku.builder().productId((shared ? 30L : 10L) + index).skuId((shared ? 40L : 20L) + index)
                .hqProductId(30L + index).hqSkuId(40L + index).price(100L).originalPrice(120L).title("蛋糕" + index)
                .imageKey("cake.png").specText("6寸").spec(Map.of("尺寸", "6寸"))
                .presaleLeadMinutes(1440).sevenDayReturn(false).build();
        return new CheckoutItemBO(null, sku, quantity, List.of());
    }
}
