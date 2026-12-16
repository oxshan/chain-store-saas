package com.chainstore.app.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.ItemSnapshot;
import com.chainstore.order.model.Order;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class AfterSalePersistenceIntegrationTest extends IntegrationTest {

    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;

    private static final long CUSTOMER = 71L;
    private static final long LOCATION = 82L;

    @Test
    void restrictsShopCustomerLocationAndTenantWhileAllowingSameNumberAcrossTenants() {
        long merchant = ids.nextId();
        String number = numbers.next();
        Order item = MerchantContext.callAs(merchant, this::createOrder);
        long shop = item.getParentOrderId();
        AfterSale sale = sale(shop, number);
        MerchantContext.runAs(merchant, () -> {
            assertThat(sales.insertForShop(sale, CUSTOMER + 1)).isZero();
            assertThat(sales.insertForShop(sale(item.getId(), number), CUSTOMER)).isZero();
            sale.setLocationId(LOCATION + 1);
            assertThat(sales.insertForShop(sale, CUSTOMER)).isZero();
            sale.setLocationId(LOCATION);
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            assertThatThrownBy(() -> sales.insertForShop(sale(shop, number), CUSTOMER))
                    .isInstanceOf(DuplicateKeyException.class);
            assertThat(lines.insertForShop(line(sale, createOrder()), shop, LOCATION)).isZero();
            assertThat(lines.insertForShop(line(sale, item), shop, LOCATION + 1)).isZero();
            assertThat(lines.insertForShop(line(sale, item), shop, LOCATION)).isOne();
            assertHidden(sale, LOCATION + 1);
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER + 1)).isEmpty();
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER + 1)).isEmpty();
        });
        long other = ids.nextId();
        MerchantContext.runAs(other, () -> {
            assertHidden(sale, LOCATION);
            assertThat(sales.insertForShop(sale(shop, number), CUSTOMER)).isZero();
            assertThat(lines.insertForShop(line(sale, item), shop, LOCATION)).isZero();
            Order own = createOrder();
            AfterSale ownSale = sale(own.getParentOrderId(), number);
            assertThat(sales.insertForShop(ownSale, CUSTOMER)).isOne();
            assertThat(lines.insertForShop(line(ownSale, item), own.getParentOrderId(), LOCATION)).isZero();
            assertThat(lines.insertForShop(line(ownSale, own), own.getParentOrderId(), LOCATION)).isOne();
        });
        MerchantContext.runAs(merchant, () -> {
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).singleElement().satisfies(saved -> {
                assertThat(saved.getMerchantId()).isEqualTo(merchant);
                assertThat(saved.getStatus()).isEqualTo(AfterSaleStatus.REFUNDING);
                assertThat(saved.getType()).isEqualTo(AfterSaleType.REFUND_ONLY);
                assertThat(saved.getAfterSaleNo()).isEqualTo(number);
                assertThat(saved.getDescription()).hasSize(500);
                assertThat(saved.getRefundAmount()).isEqualTo(120L);
                assertThat(saved.getRefundPoints()).isEqualTo(5);
                assertThat(saved.getReviewedAt()).isNull();
                assertThat(saved.getRefundedAt()).isNull();
                assertThat(saved.getCreatedAt()).isEqualTo(sale.getCreatedAt());
            });
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).singleElement().satisfies(saved -> {
                assertThat(saved.getMerchantId()).isEqualTo(merchant);
                assertThat(saved.getAfterSaleId()).isEqualTo(sale.getId());
                assertThat(saved.getItemOrderId()).isEqualTo(item.getId());
                assertThat(saved.getQuantity()).isOne();
                assertThat(saved.getRefundAmount()).isEqualTo(100L);
                assertThat(saved.getRefundPoints()).isEqualTo(5);
            });
        });
    }

    private void assertHidden(AfterSale sale, long location) {
        long shop = sale.getShopOrderId();
        assertThat(sales.selectByShop(shop, location, CUSTOMER)).isEmpty();
        assertThat(lines.selectByShop(shop, location, CUSTOMER)).isEmpty();
        assertThat(sales.selectForUpdate(sale.getId(), shop, location)).isNull();
        assertThat(sales.markRefunded(sale.getId(), shop, location, now(), null)).isZero();
    }

    @Test
    void duplicateItemRollsBackBothTablesAndReleasesNumber() {
        MerchantContext.runAs(ids.nextId(), () -> {
            Order item = createOrder();
            long shop = item.getParentOrderId();
            AfterSale sale = sale(shop, numbers.next());
            AfterSaleItem first = line(sale, item);
            assertThatThrownBy(() -> transactions.executeWithoutResult(transaction -> {
                assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
                assertThat(lines.insertForShop(first, shop, LOCATION)).isOne();
                lines.insertForShop(line(sale, item), shop, LOCATION);
            })).isInstanceOf(DuplicateKeyException.class);
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
            assertThat(lines.insertForShop(first, shop, LOCATION)).isOne();
        });
    }

    @Test
    void onlyOneConcurrentRefundCanAdvanceAndRollbackRestoresOriginalStatus() throws Exception {
        long merchant = ids.nextId();
        Order item = MerchantContext.callAs(merchant, this::createOrder);
        long shop = item.getParentOrderId();
        AfterSale sale = sale(shop, numbers.next());
        LocalDateTime time = now();
        MerchantContext.runAs(merchant, () -> {
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            assertThat(lines.insertForShop(line(sale, item), shop, LOCATION)).isOne();
            transactions.executeWithoutResult(transaction -> {
                assertThat(sales.selectForUpdate(sale.getId(), shop, LOCATION).getStatus())
                        .isEqualTo(AfterSaleStatus.REFUNDING);
                assertThat(sales.markRefunded(sale.getId(), shop, LOCATION, time, null)).isOne();
                transaction.setRollbackOnly();
            });
            assertThat(sales.markRefunded(sale.getId(), shop + 1, LOCATION, time, null)).isZero();
        });
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> update = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> transactions.execute(transaction ->
                    sales.markRefunded(sale.getId(), shop, LOCATION, time, 18L)));
        };
        try {
            var first = pool.submit(update);
            var second = pool.submit(update);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 1);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertThat(sales.markRefunded(sale.getId(), shop, LOCATION, time.plusSeconds(1), null)).isZero();
            AfterSale saved = sales.selectByShop(shop, LOCATION, CUSTOMER).getFirst();
            assertThat(saved.getStatus()).isEqualTo(AfterSaleStatus.REFUNDED);
            assertThat(saved.getRefundedAt()).isEqualTo(time);
            assertThat(saved.getUpdatedBy()).isEqualTo(18L);
        });
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    private AfterSale sale(long shop, String number) {
        AfterSale sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setShopOrderId(shop);
        sale.setLocationId(LOCATION);
        sale.setAfterSaleNo(number);
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(AfterSaleStatus.REFUNDING);
        sale.setReason("未发货");
        sale.setDescription("测".repeat(500));
        sale.setRefundAmount(120L);
        sale.setRefundPoints(5);
        sale.setCreatedAt(now());
        sale.setCreatedBy(CUSTOMER);
        return sale;
    }

    private AfterSaleItem line(AfterSale sale, Order item) {
        AfterSaleItem line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(item.getId());
        line.setQuantity(1);
        line.setRefundAmount(100L);
        line.setRefundPoints(5);
        line.setCreatedAt(now());
        line.setCreatedBy(CUSTOMER);
        return line;
    }

    private Order createOrder() {
        ItemSnapshot snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("售后商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(105L).price(105L).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order pay = order(OrderLevel.PAY);
        assertThat(orders.insertPayOrder(pay)).isOne();
        Order shop = order(OrderLevel.SHOP);
        shop.setParentOrderId(pay.getId());
        shop.setPayOrderId(pay.getId());
        assertThat(orders.insertShopOrder(shop)).isOne();
        Order item = order(OrderLevel.ITEM);
        item.setParentOrderId(shop.getId());
        item.setPayOrderId(pay.getId());
        item.setSnapshotId(snapshot.getId());
        assertThat(orders.insertItemOrder(item)).isOne();
        return item;
    }

    private Order order(OrderLevel level) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(91L);
        order.setLocationId(LOCATION);
        order.setFulfillmentType("EXPRESS");
        order.setQuantity(1);
        order.setGoodsAmount(105L);
        order.setPromotionAmount(0L);
        order.setPointsUsed(5);
        order.setPointsAmount(5L);
        order.setFreightAmount(20L);
        order.setPayAmount(level == OrderLevel.ITEM ? 100L : 120L);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(now());
        return order;
    }
}
