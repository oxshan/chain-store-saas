package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDED;
import static com.chainstore.order.enums.AfterSaleStatus.REFUNDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.AfterSaleReviewBO;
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
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.OrderAutoCompleteService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class OrderAfterSaleIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long LOCATION = 82;

    @Autowired OrderAfterSaleService service;
    @Autowired OrderAutoCompleteService completion;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired OrderMapper orders;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private long merchant;
    private long shop;
    private long pay;
    private long paidItem;
    private long freeItem;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        MerchantContext.runAs(merchant, () -> {
            Order payment = order(OrderLevel.PAY, 3, 120, 6);
            pay = payment.getId();
            assertThat(orders.insertPayOrder(payment)).isOne();
            Order parent = order(OrderLevel.SHOP, 3, 120, 6);
            shop = parent.getId();
            parent.setParentOrderId(pay);
            parent.setPayOrderId(pay);
            assertThat(orders.insertShopOrder(parent)).isOne();
            paidItem = item(2, 100, 6);
            freeItem = item(1, 0, 0);
        });
    }

    @Test
    void mixedHistoryReplaysWithoutIncrementingAndRestoresAfterRejectionOrCancellation() {
        MerchantContext.runAs(merchant, () -> {
            sale(paidItem, REFUNDED, 50, 3, 0);
            long pending = sale(paidItem, REFUNDING, 50, 3, 0);
            long zero = sale(freeItem, REFUNDING, 0, 0, 0);
            var review = sync();
            assertThat(review.getShop().getPendingQuantity()).isEqualTo(2);
            assertThat(review.getShop().getRefundedPoints()).isEqualTo(3);
            assertThat(review.getItems().get(freeItem).getPendingQuantity()).isOne();
            assertProgress("IN_PROGRESS", "IN_PROGRESS", "IN_PROGRESS", 1);
            assertThat(sync()).isEqualTo(review);
            assertThat(orders.selectItemOrderById(paidItem, LOCATION).getVersion()).isOne();
            assertThat(orders.selectShopOrderById(shop, LOCATION).getVersion()).isOne();
            changeStatus(pending, "REJECTED");
            sync();
            assertProgress("IN_PROGRESS", "PARTIAL_REFUNDED", "IN_PROGRESS", 1);
            changeStatus(zero, "CANCELLED");
            sync();
            assertProgress("PARTIAL_REFUNDED", "PARTIAL_REFUNDED", "NONE", 1);
            sale(freeItem, REFUNDED, 0, 0, 0);
            long last = sale(paidItem, REFUNDING, 50, 3, 20);
            assertThat(sync().getPendingFreightAmount()).isEqualTo(20);
            assertProgress("IN_PROGRESS", "IN_PROGRESS", "REFUNDED", 1);
            transactions.executeWithoutResult(transaction -> {
                service.lockAndReview(shop, LOCATION, CUSTOMER);
                assertThat(sales.markRefunded(last, shop, LOCATION, LocalDateTime.now(clock), null)).isOne();
                assertThat(service.synchronize(shop, LOCATION, CUSTOMER).getRefundedFreightAmount()).isEqualTo(20);
            });
            assertProgress("REFUNDED", "REFUNDED", "REFUNDED", 2);
            assertThat(orders.selectPayOrderById(pay).getReverseStatus()).isNull();
            assertThat(orders.selectShopOrderById(shop, LOCATION).getRefundedAmount()).isNull();
        });
    }

    @Test
    void requiresTransactionAndHidesForeignShopLocationAndCustomer() {
        MerchantContext.runAs(merchant, () -> {
            sale(freeItem, REFUNDING, 0, 0, 0);
            assertThatThrownBy(() -> service.synchronize(shop, LOCATION, CUSTOMER))
                    .isInstanceOf(IllegalTransactionStateException.class);
            assertHidden(LOCATION + 1, CUSTOMER);
            assertHidden(LOCATION, CUSTOMER + 1);
        });
        MerchantContext.runAs(ids.nextId(), () -> {
            assertHidden(LOCATION, CUSTOMER);
            assertThat(sales.selectHistoryForUpdate(shop)).isEmpty();
            assertThat(lines.selectHistoryForUpdate(shop)).isEmpty();
        });
        MerchantContext.runAs(merchant, () -> assertProgress("NONE", "NONE", "NONE", 0));
    }

    private void assertHidden(long location, long customer) {
        assertThatThrownBy(() -> transactions.executeWithoutResult(transaction ->
                service.synchronize(shop, location, customer))).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_NOT_FOUND));
    }

    @Test
    void duplicateReservationAndUnknownStateRollBackTheEntireWrite() {
        MerchantContext.runAs(merchant, () -> {
            assertThatThrownBy(() -> transactions.executeWithoutResult(transaction -> {
                service.lockAndReview(shop, LOCATION, CUSTOMER);
                sale(freeItem, REFUNDING, 0, 0, 0);
                service.synchronize(shop, LOCATION, CUSTOMER);
                sale(freeItem, REFUNDING, 0, 0, 0);
                service.synchronize(shop, LOCATION, CUSTOMER);
            })).isInstanceOfSatisfying(BizException.class,
                    failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
            assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
            assertProgress("NONE", "NONE", "NONE", 0);
            changeStatus(sale(freeItem, REFUNDING, 0, 0, 0), "UNKNOWN");
            assertThatThrownBy(this::sync).isInstanceOfSatisfying(BizException.class,
                    failure -> assertThat(failure.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT));
        });
    }

    @Test
    void bothHeaderAndLineAreCurrentReadsDespiteExistingRepeatableReadSnapshot() {
        var pool = Executors.newSingleThreadExecutor();
        try {
            MerchantContext.runAs(merchant, () -> transactions.executeWithoutResult(transaction -> {
                assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
                assertThat(lines.selectByShop(shop, LOCATION, CUSTOMER)).isEmpty();
                CompletableFuture.runAsync(() -> MerchantContext.runAs(merchant, () ->
                        transactions.executeWithoutResult(other -> {
                            service.lockAndReview(shop, LOCATION, CUSTOMER);
                            sale(freeItem, REFUNDING, 0, 0, 0);
                            service.synchronize(shop, LOCATION, CUSTOMER);
                        })), pool).orTimeout(10, TimeUnit.SECONDS).join();
                var review = service.lockAndReview(shop, LOCATION, CUSTOMER);
                assertThat(review.getShop().getPendingQuantity()).isOne();
                assertThat(review.getItems().get(freeItem).getPendingQuantity()).isOne();
                assertThat(service.synchronize(shop, LOCATION, CUSTOMER)).isEqualTo(review);
                assertThat(orders.selectItemOrderById(freeItem, LOCATION).getReverseStatus()).isEqualTo("NONE");
            }));
            MerchantContext.runAs(merchant, () -> assertProgress("IN_PROGRESS", "NONE", "IN_PROGRESS", 0));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentResultsOnlyBookTheSameSuccessOnce() throws Exception {
        long pending = MerchantContext.callAs(merchant, () -> {
            long saleId = sale(paidItem, REFUNDING, 50, 3, 0);
            sync();
            return saleId;
        });
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> result = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> transactions.execute(transaction -> {
                service.lockAndReview(shop, LOCATION, CUSTOMER);
                int changed = sales.markRefunded(pending, shop, LOCATION, LocalDateTime.now(clock), null);
                var review = service.synchronize(shop, LOCATION, CUSTOMER);
                assertThat(review.getShop().getRefundedAmount()).isEqualTo(50);
                return changed;
            }));
        };
        try {
            var first = pool.submit(result);
            var second = pool.submit(result);
            assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isOne();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertProgress("PARTIAL_REFUNDED", "PARTIAL_REFUNDED", "NONE", 1);
            assertThat(orders.selectItemOrderById(paidItem, LOCATION).getVersion()).isEqualTo(2);
        });
    }

    @Test
    void competingCompletionAndReservationCannotBothWin() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var complete = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return MerchantContext.callAs(merchant, () -> completion.autoCompleteIfExpired(shop));
            });
            var reserve = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    MerchantContext.runAs(merchant, () -> transactions.executeWithoutResult(transaction -> {
                        service.lockAndReview(shop, LOCATION, CUSTOMER);
                        sale(freeItem, REFUNDING, 0, 0, 0);
                        service.synchronize(shop, LOCATION, CUSTOMER);
                    }));
                    return true;
                } catch (BizException conflict) {
                    assertThat(conflict.errorCode()).isEqualTo(ORDER_STATUS_CONFLICT);
                    return false;
                }
            });
            boolean won = reserve.get(15, TimeUnit.SECONDS);
            assertThat(complete.get(15, TimeUnit.SECONDS)).isEqualTo(!won);
            MerchantContext.runAs(merchant, () -> {
                assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).hasSize(won ? 1 : 0);
                assertThat(orders.selectShopOrderById(shop, LOCATION).getStatus())
                        .isEqualTo(won ? OrderStatus.RECEIVED : OrderStatus.COMPLETED);
                assertThat(orders.selectShopOrderById(shop, LOCATION).getReverseStatus())
                        .isEqualTo(won ? "IN_PROGRESS" : "NONE");
            });
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private AfterSaleReviewBO sync() {
        return transactions.execute(transaction -> service.synchronize(shop, LOCATION, CUSTOMER));
    }

    private void changeStatus(long saleId, String status) {
        assertThat(jdbc.sql("UPDATE ord_after_sale SET status = ? WHERE id = ?")
                .params(status, saleId).update()).isOne();
    }

    private void assertProgress(String parent, String first, String second, int quantity) {
        Order item = orders.selectItemOrderById(paidItem, LOCATION);
        assertThat(item.getRefundedQuantity()).isEqualTo(quantity);
        assertThat(item.getRefundedAmount()).isEqualTo(quantity * 50L);
        assertThat(item.getReverseStatus()).isEqualTo(first);
        assertThat(orders.selectItemOrderById(freeItem, LOCATION).getReverseStatus()).isEqualTo(second);
        assertThat(orders.selectShopOrderById(shop, LOCATION).getReverseStatus()).isEqualTo(parent);
        assertThat(orders.selectShopOrderById(shop, LOCATION).getStatus()).isEqualTo(OrderStatus.RECEIVED);
    }

    private long sale(long item, AfterSaleStatus status, long amount, int points, long freight) {
        AfterSale sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setShopOrderId(shop);
        sale.setLocationId(LOCATION);
        sale.setAfterSaleNo(numbers.next());
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setStatus(status);
        sale.setReason("退货");
        sale.setRefundAmount(amount + freight);
        sale.setRefundPoints(points);
        sale.setCreatedAt(LocalDateTime.now(clock));
        assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
        AfterSaleItem line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(item);
        line.setQuantity(1);
        line.setRefundAmount(amount);
        line.setRefundPoints(points);
        line.setCreatedAt(sale.getCreatedAt());
        assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
        return sale.getId();
    }

    private long item(int quantity, long amount, int points) {
        ItemSnapshot snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("售后商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(amount).price(amount).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order item = order(OrderLevel.ITEM, quantity, amount, points);
        item.setParentOrderId(shop);
        item.setPayOrderId(pay);
        item.setSnapshotId(snapshot.getId());
        assertThat(orders.insertItemOrder(item)).isOne();
        return item.getId();
    }

    private Order order(OrderLevel level, int quantity, long amount, int points) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(91L);
        order.setLocationId(LOCATION);
        order.setFulfillmentType("EXPRESS");
        order.setQuantity(quantity);
        order.setGoodsAmount(106L);
        order.setPromotionAmount(0L);
        order.setPointsUsed(points);
        order.setPointsAmount((long) points);
        order.setFreightAmount(20L);
        order.setPayAmount(amount);
        order.setStatus(OrderStatus.RECEIVED);
        order.setCreatedAt(LocalDateTime.now(clock));
        order.setExpiredAt(order.getCreatedAt().minusMinutes(1));
        return order;
    }
}
