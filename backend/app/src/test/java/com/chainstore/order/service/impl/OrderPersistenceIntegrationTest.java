package com.chainstore.order.service.impl;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static com.chainstore.order.api.dto.OrderStatus.CREATED;
import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static com.chainstore.order.enums.OrderLevel.ITEM;
import static com.chainstore.order.enums.OrderLevel.PAY;
import static com.chainstore.order.enums.OrderLevel.SHOP;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.ChainStoreApplication;
import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderAddressMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderAddress;
import com.chainstore.order.model.OrderOperateLog;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@ContextConfiguration(classes = ChainStoreApplication.class)
class OrderPersistenceIntegrationTest extends IntegrationTest {

    private static final long LOCATION = 71L;
    private static final long OTHER_LOCATION = 72L;

    @Autowired
    OrderMapper orders;
    @Autowired
    OrderAddressMapper addresses;
    @Autowired
    OrderOperateLogMapper logs;
    @Autowired
    ItemSnapshotStore snapshots;
    @Autowired
    ItemSnapshotMapper snapshotMapper;
    @Autowired
    SnowflakeIdGenerator ids;
    @Autowired
    Clock clock;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JsonMapper json;

    private Order pay;
    private Order shop;
    private Order item;

    private void initialize(MerchantEntity row) {
        row.setId(ids.nextId());
        row.setCreatedAt(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS));
        row.setCreatedBy(51L);
    }

    private Order order(OrderLevel level) {
        Order row = new Order();
        initialize(row);
        row.setOrderNo("%018d".formatted(row.getId()));
        row.setLevel(level);
        row.setCustomerId(51L);
        row.setMemberId(52L);
        row.setStatus(CREATED);
        row.setQuantity(level == ITEM ? 1 : 2);
        row.setGoodsAmount(row.getQuantity() * 1000L);
        row.setPromotionAmount(row.getQuantity() * 100L);
        row.setPointsUsed(row.getQuantity() * 50);
        row.setPointsAmount(row.getQuantity() * 50L);
        row.setPayAmount(level == ITEM ? 850L : 1900L);
        row.setExtra("{\"test\": true}");
        if (level != ITEM) {
            row.setFreightAmount(200L);
            row.setExpiredAt(row.getCreatedAt().plusMinutes(15));
        }
        if (level == PAY) {
            row.setPlatformType("H5");
        } else {
            row.setParentOrderId(level == SHOP ? pay.getId() : shop.getId());
            row.setPayOrderId(pay.getId());
            row.setLocationId(LOCATION);
            row.setFulfillmentType("EXPRESS");
        }
        if (level == SHOP) {
            row.setPromotionDetail("{\"coupon\": 200}");
            row.setBuyerRemark("生日蛋糕");
        }
        if (level == ITEM) {
            row.setProductId(61L);
            row.setSkuId(62L);
            row.setHqProductId(63L);
            row.setHqSkuId(64L);
        }
        return row;
    }

    private long snapshot() {
        return snapshots.getOrCreate(ItemSnapshot.builder()
                .title("蛋糕").imageKey("cake.png").specText("").spec(Map.of()).options(List.of())
                .originalPrice(1200L).price(1000L).sevenDayReturn(false).presaleLeadMinutes(0)
                .detail(json.createObjectNode()).build());
    }

    private void insertTree() {
        pay = order(PAY);
        assertThat(orders.insertPayOrder(pay)).isOne();
        shop = order(SHOP);
        assertThat(orders.insertShopOrder(shop)).isOne();
        item = order(ITEM);
        item.setSnapshotId(snapshot());
        assertThat(orders.insertItemOrder(item)).isOne();
        Order second = order(ITEM);
        second.setSkuId(65L);
        second.setSnapshotId(snapshot());
        assertThat(orders.insertItemOrder(second)).isOne();
    }

    private void createTree(long merchantId) {
        runAs(merchantId, () -> transactions.executeWithoutResult(status -> insertTree()));
    }

    private OrderAddress address(long orderId, String type) {
        var address = new OrderAddress();
        initialize(address);
        address.setOrderId(orderId);
        address.setAddressType(type);
        address.setName("客".repeat(30));
        address.setPhone("13800000000");
        address.setProvinceCode("440000");
        address.setCityCode("441900");
        address.setProvince("广东省");
        address.setCity("东莞市");
        address.setDetail("路".repeat(120));
        return address;
    }

    private OrderOperateLog log(long orderId, OrderLevel level) {
        var log = new OrderOperateLog();
        initialize(log);
        log.setOrderId(orderId);
        log.setLevel(level);
        log.setOperateType("STATUS_CHANGE");
        log.setOperatorType("SYSTEM");
        log.setToContent("{\"status\": \"CREATED\"}");
        return log;
    }

    @Test
    void loadsOnlyTheCorrectChildrenAndPreservesPricingAndSnapshotReferences() {
        createTree(11123701L);
        runAs(11123701L, () -> {
            Order payment = orders.selectPayOrderById(pay.getId());
            assertThat(payment.getMerchantId()).isEqualTo(11123701L);
            assertThat(payment.getLevel()).isEqualTo(PAY);
            assertThat(payment.getParentOrderId()).isNull();
            assertThat(payment.getPayOrderId()).isNull();
            assertThat(payment.getOrderNo()).isEqualTo(pay.getOrderNo());
            assertThat(payment.getExpiredAt()).isEqualTo(pay.getExpiredAt());
            assertThat(payment.getVisible()).isTrue();
            assertThat(payment.getCreatedBy()).isEqualTo(51L);
            assertThat(payment.getUpdatedAt()).isEqualTo(pay.getCreatedAt());
            assertThat(payment.getVersion()).isZero();
            List<Order> shops = orders.selectShopOrdersByPayId(pay.getId());
            assertThat(shops).extracting(Order::getId).containsExactly(shop.getId());
            Order store = orders.selectShopOrderById(shop.getId(), LOCATION);
            assertThat(store.getLevel()).isEqualTo(SHOP);
            assertThat(store.getParentOrderId()).isEqualTo(pay.getId());
            assertThat(store.getPayOrderId()).isEqualTo(pay.getId());
            assertThat(store.getBuyerRemark()).isEqualTo(shop.getBuyerRemark());
            assertThat(json.readTree(store.getPromotionDetail()).get("coupon").asInt()).isEqualTo(200);
            List<Order> items = orders.selectItemsByShopId(shop.getId(), LOCATION);
            assertThat(items).hasSize(2).allSatisfy(line -> {
                assertThat(line.getLevel()).isEqualTo(ITEM);
                assertThat(line.getMerchantId()).isEqualTo(11123701L);
                assertThat(line.getParentOrderId()).isEqualTo(shop.getId());
                assertThat(line.getPayOrderId()).isEqualTo(pay.getId());
                assertThat(line.getSnapshotId()).isEqualTo(item.getSnapshotId());
                assertThat(line.getRefundedAmount()).isZero();
                assertThat(line.getPayAmount()).isEqualTo(
                        line.getGoodsAmount() - line.getPromotionAmount() - line.getPointsAmount());
            });
            assertThat(snapshotMapper.selectCount(null)).isOne();
            assertThat(store.getPayAmount()).isEqualTo(
                    items.stream().mapToLong(Order::getPayAmount).sum() + store.getFreightAmount());
            assertThat(payment.getPayAmount()).isEqualTo(shops.stream().mapToLong(Order::getPayAmount).sum());
        });
    }

    @Test
    void preservesNullDistrictAndStreetAndFullSourceColumnWidths() {
        createTree(11123702L);
        runAs(11123702L, () -> {
            var receiver = address(shop.getId(), "SHIP_TO");
            assertThat(addresses.insertShopAddress(receiver, LOCATION)).isOne();
            var sender = address(shop.getId(), "SHIP_FROM");
            sender.setName("发".repeat(64));
            sender.setPhone("1".repeat(20));
            sender.setProvinceCode("2".repeat(12));
            sender.setCityCode("3".repeat(12));
            sender.setDistrictCode("4".repeat(12));
            sender.setProvince("省".repeat(64));
            sender.setCity("市".repeat(64));
            sender.setDistrict("区".repeat(64));
            sender.setStreet("街".repeat(255));
            sender.setDetail("楼".repeat(255));
            assertThat(addresses.insertShopAddress(sender, LOCATION)).isOne();
            assertThatThrownBy(() -> addresses.insertShopAddress(address(shop.getId(), "SHIP_TO"), LOCATION))
                    .isInstanceOf(DuplicateKeyException.class);
            var stored = addresses.selectShopAddresses(shop.getId(), LOCATION);
            assertThat(stored).hasSize(2).allSatisfy(row -> assertThat(row.getMerchantId()).isEqualTo(11123702L));
            assertThat(stored).usingRecursiveFieldByFieldElementComparatorIgnoringFields(
                    "merchantId", "updatedAt", "updatedBy").containsExactly(receiver, sender);
        });
    }

    @Test
    void globalOrderNumberRejectsDuplicatesAcrossMerchantsAndLevels() {
        createTree(11123703L);
        runAs(11123704L, () -> {
            Order duplicate = order(PAY);
            duplicate.setOrderNo(item.getOrderNo());
            assertThatThrownBy(() -> orders.insertPayOrder(duplicate)).isInstanceOf(DuplicateKeyException.class);
            assertThat(orders.selectPayOrderById(duplicate.getId())).isNull();
        });
    }

    @Test
    void rejectsMismatchedParentPaymentCustomerLocationAndSnapshot() {
        createTree(11123705L);
        long foreignSnapshot = MerchantContext.callAs(11123706L, () -> transactions.execute(status -> snapshot()));
        runAs(11123705L, () -> {
            Order wrongPay = order(SHOP);
            assertThatThrownBy(() -> orders.insertPayOrder(wrongPay))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(orders.selectPayOrderById(wrongPay.getId())).isNull();
            Order wrongShop = order(SHOP);
            wrongShop.setParentOrderId(item.getId());
            wrongShop.setPayOrderId(item.getId());
            assertThat(orders.insertShopOrder(wrongShop)).isZero();
            wrongShop.setParentOrderId(pay.getId());
            assertThat(orders.insertShopOrder(wrongShop)).isZero();
            wrongShop.setPayOrderId(pay.getId());
            wrongShop.setCustomerId(99L);
            assertThat(orders.insertShopOrder(wrongShop)).isZero();
            assertThat(orders.selectShopOrderById(wrongShop.getId(), LOCATION)).isNull();

            Order wrongItem = order(ITEM);
            wrongItem.setSnapshotId(foreignSnapshot);
            assertThat(orders.insertItemOrder(wrongItem)).isZero();
            wrongItem.setSnapshotId(item.getSnapshotId());
            wrongItem.setParentOrderId(pay.getId());
            assertThat(orders.insertItemOrder(wrongItem)).isZero();
            wrongItem.setParentOrderId(shop.getId());
            wrongItem.setLocationId(OTHER_LOCATION);
            assertThat(orders.insertItemOrder(wrongItem)).isZero();
            wrongItem.setLocationId(LOCATION);
            wrongItem.setPayOrderId(item.getId());
            assertThat(orders.insertItemOrder(wrongItem)).isZero();
            assertThat(orders.selectItemOrderById(wrongItem.getId(), LOCATION)).isNull();
        });
    }

    private void insertHistory() {
        assertThat(addresses.insertShopAddress(address(shop.getId(), "SHIP_TO"), LOCATION)).isOne();
        assertThat(logs.insertPayLog(log(pay.getId(), PAY))).isOne();
        assertThat(logs.insertShopLog(log(shop.getId(), SHOP), LOCATION)).isOne();
        assertThat(logs.insertItemLog(log(item.getId(), ITEM), LOCATION)).isOne();
    }

    @Test
    void logsRequireMatchingOrderAndLevelAndAddressesRequireShop() {
        createTree(11123707L);
        runAs(11123707L, () -> {
            insertHistory();
            assertThat(logs.selectPayLogs(pay.getId())).singleElement().satisfies(row -> {
                assertThat(row.getMerchantId()).isEqualTo(11123707L);
                assertThat(row.getLevel()).isEqualTo(PAY);
                assertThat(row.getOperatorId()).isNull();
                assertThat(json.readTree(row.getToContent()).get("status").asString()).isEqualTo("CREATED");
            });
            assertThat(logs.selectShopLogs(shop.getId(), LOCATION)).extracting(OrderOperateLog::getLevel)
                    .containsExactly(SHOP);
            assertThat(logs.selectItemLogs(item.getId(), LOCATION)).extracting(OrderOperateLog::getLevel)
                    .containsExactly(ITEM);
            assertThat(logs.insertPayLog(log(shop.getId(), PAY))).isZero();
            assertThat(logs.insertShopLog(log(shop.getId(), PAY), LOCATION)).isZero();
            assertThat(logs.insertItemLog(log(shop.getId(), SHOP), LOCATION)).isZero();
            assertThat(logs.selectPayLogs(shop.getId())).isEmpty();
            assertThat(logs.selectShopLogs(item.getId(), LOCATION)).isEmpty();
            assertThat(logs.selectItemLogs(shop.getId(), LOCATION)).isEmpty();
            assertThat(addresses.insertShopAddress(address(pay.getId(), "SHIP_TO"), LOCATION)).isZero();
            assertThat(addresses.insertShopAddress(address(item.getId(), "SHIP_TO"), LOCATION)).isZero();
            assertThat(addresses.selectShopAddresses(item.getId(), LOCATION)).isEmpty();
            assertThat(addresses.selectShopAddresses(pay.getId(), LOCATION)).isEmpty();
        });
    }

    private Order change(Order source, OrderLevel level) {
        Order change = new Order();
        change.setId(source.getId());
        change.setLevel(level);
        change.setLocationId(LOCATION);
        change.setVersion(0);
        change.setStatus(PAID);
        change.setPayTime(LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS));
        change.setUpdatedAt(change.getPayTime());
        return change;
    }

    @Test
    void levelAndLocationRestrictPrimaryKeysListsAndStatusChanges() {
        createTree(11123708L);
        runAs(11123708L, () -> {
            insertHistory();
            assertThat(orders.selectPayOrderById(shop.getId())).isNull();
            assertThat(orders.selectShopOrderById(item.getId(), LOCATION)).isNull();
            assertThat(orders.selectItemOrderById(shop.getId(), LOCATION)).isNull();
            assertThat(orders.selectShopOrdersByPayId(shop.getId())).isEmpty();
            assertThat(orders.selectItemsByShopId(pay.getId(), LOCATION)).isEmpty();
            assertThat(orders.updatePayStatus(change(shop, PAY), CREATED)).isZero();
            assertThat(orders.updateShopStatus(change(item, SHOP), CREATED)).isZero();
            assertThat(orders.updateItemStatus(change(shop, ITEM), CREATED)).isZero();

            assertThat(orders.selectShopOrderById(shop.getId(), OTHER_LOCATION)).isNull();
            assertThat(orders.selectItemOrderById(item.getId(), OTHER_LOCATION)).isNull();
            assertThat(orders.selectItemsByShopId(shop.getId(), OTHER_LOCATION)).isEmpty();
            assertThat(addresses.selectShopAddresses(shop.getId(), OTHER_LOCATION)).isEmpty();
            assertThat(addresses.insertShopAddress(address(shop.getId(), "SHIP_FROM"), OTHER_LOCATION)).isZero();
            assertThat(logs.selectShopLogs(shop.getId(), OTHER_LOCATION)).isEmpty();
            assertThat(logs.insertItemLog(log(item.getId(), ITEM), OTHER_LOCATION)).isZero();
            Order wrongLocation = change(shop, SHOP);
            wrongLocation.setLocationId(OTHER_LOCATION);
            assertThat(orders.updateShopStatus(wrongLocation, CREATED)).isZero();

            assertThat(orders.updateItemStatus(change(item, ITEM), PAID)).isZero();
            assertThat(orders.updateItemStatus(change(item, ITEM), CREATED)).isOne();
            assertThat(orders.updateShopStatus(change(shop, SHOP), CREATED)).isOne();
            Order payment = change(pay, PAY);
            assertThat(orders.updatePayStatus(payment, CREATED)).isOne();
            assertThat(orders.updatePayStatus(payment, PAID)).isZero();
            assertThat(orders.selectItemOrderById(item.getId(), LOCATION).getStatus()).isEqualTo(PAID);
            assertThat(orders.selectShopOrderById(shop.getId(), LOCATION).getVersion()).isOne();
            Order stored = orders.selectPayOrderById(pay.getId());
            assertThat(stored.getStatus()).isEqualTo(PAID);
            assertThat(stored.getPayTime()).isEqualTo(payment.getPayTime());
            assertThat(stored.getExpiredAt()).isNull();
            assertThat(stored.getVersion()).isOne();
        });
    }

    @Test
    void foreignMerchantCannotReadChangeOrAttachAnything() {
        createTree(11123709L);
        runAs(11123709L, this::insertHistory);
        runAs(11123710L, () -> {
            assertThat(orders.selectPayOrderById(pay.getId())).isNull();
            assertThat(orders.selectShopOrderById(shop.getId(), LOCATION)).isNull();
            assertThat(orders.selectItemOrderById(item.getId(), LOCATION)).isNull();
            assertThat(orders.selectShopOrdersByPayId(pay.getId())).isEmpty();
            assertThat(orders.selectItemsByShopId(shop.getId(), LOCATION)).isEmpty();
            assertThat(orders.updatePayStatus(change(pay, PAY), CREATED)).isZero();
            assertThat(orders.updateShopStatus(change(shop, SHOP), CREATED)).isZero();
            assertThat(orders.updateItemStatus(change(item, ITEM), CREATED)).isZero();
            assertThat(orders.insertShopOrder(order(SHOP))).isZero();
            Order foreignParent = order(ITEM);
            foreignParent.setSnapshotId(transactions.execute(status -> snapshot()));
            assertThat(orders.insertItemOrder(foreignParent)).isZero();
            assertThat(addresses.insertShopAddress(address(shop.getId(), "SHIP_FROM"), LOCATION)).isZero();
            assertThat(addresses.selectShopAddresses(shop.getId(), LOCATION)).isEmpty();
            assertThat(logs.insertPayLog(log(pay.getId(), PAY))).isZero();
            assertThat(logs.insertShopLog(log(shop.getId(), SHOP), LOCATION)).isZero();
            assertThat(logs.insertItemLog(log(item.getId(), ITEM), LOCATION)).isZero();
            assertThat(logs.selectPayLogs(pay.getId())).isEmpty();
            assertThat(logs.selectShopLogs(shop.getId(), LOCATION)).isEmpty();
            assertThat(logs.selectItemLogs(item.getId(), LOCATION)).isEmpty();
        });
        runAs(11123709L, () -> {
            assertThat(orders.selectPayOrderById(pay.getId()).getStatus()).isEqualTo(CREATED);
            assertThat(orders.selectShopOrdersByPayId(pay.getId())).hasSize(1);
            assertThat(orders.selectItemsByShopId(shop.getId(), LOCATION)).hasSize(2);
            assertThat(addresses.selectShopAddresses(shop.getId(), LOCATION)).hasSize(1);
            assertThat(logs.selectShopLogs(shop.getId(), LOCATION)).hasSize(1);
        });
        assertThatThrownBy(() -> orders.selectPayOrderById(pay.getId()))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> orders.insertPayOrder(order(PAY)))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void duplicateAddressRollsBackOrdersSnapshotAddressesAndLogs() {
        runAs(11123711L, () -> {
            assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
                insertTree();
                insertHistory();
                addresses.insertShopAddress(address(shop.getId(), "SHIP_TO"), LOCATION);
            })).isInstanceOf(DuplicateKeyException.class);
            assertThat(orders.selectPayOrderById(pay.getId())).isNull();
            assertThat(orders.selectShopOrderById(shop.getId(), LOCATION)).isNull();
            assertThat(orders.selectItemOrderById(item.getId(), LOCATION)).isNull();
            assertThat(snapshotMapper.selectById(item.getSnapshotId())).isNull();
            transactions.executeWithoutResult(status -> {
                assertThat(orders.insertPayOrder(pay)).isOne();
                assertThat(orders.insertShopOrder(shop)).isOne();
                item.setSnapshotId(snapshot());
                assertThat(orders.insertItemOrder(item)).isOne();
                assertThat(addresses.selectShopAddresses(shop.getId(), LOCATION)).isEmpty();
                assertThat(logs.selectPayLogs(pay.getId())).isEmpty();
                assertThat(logs.selectShopLogs(shop.getId(), LOCATION)).isEmpty();
                assertThat(logs.selectItemLogs(item.getId(), LOCATION)).isEmpty();
                status.setRollbackOnly();
            });
        });
    }

    @Test
    @Timeout(30)
    void competingStatusUpdatesCanOnlyConsumeTheOriginalVersionOnce() throws Exception {
        long merchantId = 11123712L;
        createTree(merchantId);
        var start = new CyclicBarrier(2);
        var pool = Executors.newSingleThreadExecutor();
        try {
            var competing = pool.submit(() -> {
                start.await(5, SECONDS);
                return MerchantContext.callAs(merchantId, () -> orders.updatePayStatus(change(pay, PAY), CREATED));
            });
            start.await(5, SECONDS);
            int current = MerchantContext.callAs(merchantId, () -> orders.updatePayStatus(change(pay, PAY), CREATED));
            assertThat(List.of(current, competing.get(10, SECONDS))).containsExactlyInAnyOrder(0, 1);
            runAs(merchantId, () -> {
                Order result = orders.selectPayOrderById(pay.getId());
                assertThat(result.getVersion()).isOne();
                assertThat(result.getStatus()).isEqualTo(PAID);
            });
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, SECONDS)).isTrue();
        }
    }
}
