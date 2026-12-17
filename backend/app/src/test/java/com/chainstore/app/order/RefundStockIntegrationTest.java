package com.chainstore.app.order;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.order.api.OrderErrorCode;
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
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundStockService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class RefundStockIntegrationTest extends IntegrationTest {

    private static final long CUSTOMER = 71;
    private static final long WAREHOUSE = 82;
    private static final long PICKUP = 83;
    private static final long SKU = 91;
    private static final long OTHER = 92;

    @Autowired RefundStockService refunds;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired StockApi stock;
    @Autowired OrderMapper orders;
    @Autowired AfterSaleMapper sales;
    @Autowired AfterSaleItemMapper lines;
    @Autowired ItemSnapshotMapper snapshots;
    @Autowired SnowflakeIdGenerator ids;
    @Autowired OrderNoGenerator numbers;
    @Autowired Clock clock;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcClient jdbc;

    private long merchant;
    private long pay;
    private long shop;
    private long paid;
    private long free;
    private long other;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        MerchantContext.runAs(merchant, () -> transactions.executeWithoutResult(transaction -> {
            Order payment = order(OrderLevel.PAY, 5, 150);
            pay = payment.getId();
            assertThat(orders.insertPayOrder(payment)).isOne();
            Order parent = order(OrderLevel.SHOP, 5, 150);
            shop = parent.getId();
            parent.setParentOrderId(pay);
            parent.setPayOrderId(pay);
            parent.setPickupLocationId(PICKUP);
            assertThat(orders.insertShopOrder(parent)).isOne();
            paid = item(SKU, 3, 150);
            free = item(SKU, 1, 0);
            other = item(OTHER, 1, 0);
            for (long sku : List.of(SKU, OTHER)) {
                jdbc.sql("""
                        INSERT INTO inv_sku_stock (id, merchant_id, location_id, sku_id, available, created_at, updated_at)
                        VALUES (?, ?, ?, ?, 10, NOW(3), NOW(3))
                        """).params(ids.nextId(), merchant, WAREHOUSE, sku).update();
            }
            stock.deduct(WAREHOUSE, List.of(new StockLine(SKU, 4), new StockLine(OTHER, 1)), parent.getOrderNo());
        }));
    }

    @Test
    void aggregatesOnlyTargetLinesAndReplaysPartialSuccessWithAnotherSalePending() {
        MerchantContext.runAs(merchant, () -> {
            var first = request(paid, free);
            var pending = request(other);
            assertThat(success(first)).isOne();
            assertStock(8, 9, 1);
            assertLedger(first, SKU, 2);
            var second = request(paid);
            assertThat(success(second)).isOne();
            var third = request(paid);
            restore(first);
            restore(second);
            assertStock(9, 9, 2);
            assertLedger(second, SKU, 1);
            assertThat(success(third)).isOne();
            assertThat(success(pending)).isOne();
            restore(pending);
            assertLedger(third, SKU, 1);
            assertLedger(pending, OTHER, 1);
            assertStock(10, 10, 4);
        });
    }

    @Test
    void rejectsUnsynchronizedOrPendingSuccessAndRollsBackStockWithOuterTransaction() {
        MerchantContext.runAs(merchant, () -> {
            var sale = request(free, other);
            reject(ORDER_STATUS_CONFLICT, () -> restore(sale));
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(transaction -> {
                afterSales.lockAndReview(shop, WAREHOUSE, CUSTOMER);
                assertThat(mark(sale)).isOne();
                refunds.restore(shop, WAREHOUSE, CUSTOMER, sale.getId());
            }));
            transactions.executeWithoutResult(transaction -> {
                assertThat(success(sale)).isOne();
                assertStock(7, 10, 2);
                transaction.setRollbackOnly();
            });
            assertStock(6, 9, 0);
            assertThat(sales.selectByShop(shop, WAREHOUSE, CUSTOMER).getFirst().getStatus())
                    .isEqualTo(AfterSaleStatus.REFUNDING);
            assertThat(orders.selectItemOrderById(free, WAREHOUSE).getRefundedQuantity()).isZero();
            assertThat(success(sale)).isOne();
            assertStock(7, 10, 2);
            assertLedger(sale, SKU, 1);
            assertLedger(sale, OTHER, 1);
        });
    }

    @Test
    void secondSkuOverflowRollsBackFirstLedgerAndRefundThenAllowsRetry() {
        MerchantContext.runAs(merchant, () -> {
            var sale = request(free, other);
            setOtherStock(Integer.MAX_VALUE);
            assertThatThrownBy(() -> success(sale)).isInstanceOf(DataAccessException.class);
            assertStock(6, Integer.MAX_VALUE, 0);
            assertThat(sales.selectByShop(shop, WAREHOUSE, CUSTOMER).getFirst().getStatus())
                    .isEqualTo(AfterSaleStatus.REFUNDING);
            assertThat(orders.selectItemOrderById(free, WAREHOUSE).getRefundedQuantity()).isZero();
            setOtherStock(9);
            assertThat(success(sale)).isOne();
            assertStock(7, 10, 2);
            assertLedger(sale, SKU, 1);
            assertLedger(sale, OTHER, 1);
        });
    }

    private void setOtherStock(int quantity) {
        assertThat(jdbc.sql("""
                UPDATE inv_sku_stock SET available = ? WHERE merchant_id = ? AND location_id = ? AND sku_id = ?
                """).params(quantity, merchant, WAREHOUSE, OTHER).update()).isOne();
    }

    @Test
    void requiresTransactionAndHidesForeignMerchantShopLocationCustomerAndSale() {
        var sale = MerchantContext.callAs(merchant, () -> request(paid));
        MerchantContext.runAs(merchant, () -> {
            assertThatThrownBy(() -> refunds.restore(shop, WAREHOUSE, CUSTOMER, sale.getId()))
                    .isInstanceOf(IllegalTransactionStateException.class);
            hidden(pay, WAREHOUSE, CUSTOMER, sale.getId());
            hidden(shop, PICKUP, CUSTOMER, sale.getId());
            hidden(shop, WAREHOUSE, CUSTOMER + 1, sale.getId());
            hidden(shop, WAREHOUSE, CUSTOMER, ids.nextId());
            long originalShop = shop;
            Order payment = order(OrderLevel.PAY, 1, 0);
            pay = payment.getId();
            assertThat(orders.insertPayOrder(payment)).isOne();
            Order parent = order(OrderLevel.SHOP, 1, 0);
            shop = parent.getId();
            parent.setParentOrderId(pay);
            parent.setPayOrderId(pay);
            assertThat(orders.insertShopOrder(parent)).isOne();
            long foreignItem = item(SKU, 1, 0);
            hidden(shop, WAREHOUSE, CUSTOMER, sale.getId());
            jdbc.sql("UPDATE ord_after_sale_item SET item_order_id = ? WHERE after_sale_id = ?")
                    .params(foreignItem, sale.getId()).update();
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(transaction ->
                    refunds.restore(originalShop, WAREHOUSE, CUSTOMER, sale.getId())));
        });
        MerchantContext.runAs(ids.nextId(), () -> hidden(sale.getShopOrderId(), WAREHOUSE, CUSTOMER, sale.getId()));
        MerchantContext.runAs(merchant, () -> assertStock(6, 9, 0));
    }

    @Test
    void rejectsTamperedItemAndCumulativeOverdrawBeforeAnyFurtherRestoration() {
        MerchantContext.runAs(merchant, () -> {
            var first = request(paid);
            success(first);
            var second = request(paid);
            success(second);
            jdbc.sql("UPDATE ord_after_sale_item SET quantity = 3 WHERE after_sale_id = ?")
                    .param(second.getId()).update();
            reject(ORDER_STATUS_CONFLICT, () -> restore(first));
            jdbc.sql("UPDATE ord_after_sale_item SET quantity = 1, item_order_id = ? WHERE after_sale_id = ?")
                    .params(shop, second.getId()).update();
            reject(ORDER_STATUS_CONFLICT, () -> restore(second));
            assertStock(8, 9, 2);
        });
    }

    @Test
    void concurrentDuplicateSuccessBooksOneZeroCashReturn() throws Exception {
        var sale = MerchantContext.callAs(merchant, () -> request(free));
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> success(sale));
        };
        try {
            var first = pool.submit(callback);
            var second = pool.submit(callback);
            assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isOne();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertStock(7, 9, 1);
            assertLedger(sale, SKU, 1);
        });
    }

    private int success(AfterSale sale) {
        return transactions.execute(transaction -> {
            afterSales.lockAndReview(shop, WAREHOUSE, CUSTOMER);
            int changed = mark(sale);
            afterSales.synchronize(shop, WAREHOUSE, CUSTOMER);
            refunds.restore(shop, WAREHOUSE, CUSTOMER, sale.getId());
            return changed;
        });
    }

    private int mark(AfterSale sale) {
        return sales.markRefunded(sale.getId(), shop, WAREHOUSE, LocalDateTime.now(clock), null);
    }

    private void restore(AfterSale sale) {
        transactions.executeWithoutResult(transaction -> refunds.restore(shop, WAREHOUSE, CUSTOMER, sale.getId()));
    }

    private void hidden(long shopId, long location, long customer, long saleId) {
        reject(ORDER_NOT_FOUND, () -> transactions.executeWithoutResult(transaction ->
                refunds.restore(shopId, location, customer, saleId)));
    }

    private void reject(OrderErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private void assertStock(int actual, int otherStock, int ledgerCount) {
        assertThat(stock.available(WAREHOUSE, List.of(SKU, OTHER, 99L)))
                .containsEntry(SKU, actual).containsEntry(OTHER, otherStock).containsEntry(99L, 0);
        assertThat(stock.available(PICKUP, List.of(SKU, OTHER))).containsEntry(SKU, 0).containsEntry(OTHER, 0);
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM inv_stock_ledger WHERE merchant_id = ? AND biz_type = 'REFUND_RETURN'
                """).param(merchant).query(Integer.class).single()).isEqualTo(ledgerCount);
    }

    private void assertLedger(AfterSale sale, long sku, int quantity) {
        assertThat(jdbc.sql("""
                SELECT change_qty FROM inv_stock_ledger WHERE merchant_id = ? AND location_id = ?
                    AND biz_type = 'REFUND_RETURN' AND biz_no = ? AND sku_id = ?
                """).params(merchant, WAREHOUSE, sale.getAfterSaleNo(), sku).query(Integer.class).list())
                .containsExactly(quantity);
    }

    private AfterSale request(Long... itemIds) {
        return transactions.execute(transaction -> {
            afterSales.lockAndReview(shop, WAREHOUSE, CUSTOMER);
            AfterSale sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(WAREHOUSE);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("未取货");
            sale.setRefundAmount(List.of(itemIds).contains(paid) ? 50L : 0L);
            sale.setRefundPoints(0);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            for (long itemId : itemIds) {
                var line = new AfterSaleItem();
                line.setId(ids.nextId());
                line.setAfterSaleId(sale.getId());
                line.setItemOrderId(itemId);
                line.setQuantity(1);
                line.setRefundAmount(itemId == paid ? 50L : 0L);
                line.setRefundPoints(0);
                line.setCreatedAt(sale.getCreatedAt());
                assertThat(lines.insertForShop(line, shop, WAREHOUSE)).isOne();
            }
            afterSales.synchronize(shop, WAREHOUSE, CUSTOMER);
            return sale;
        });
    }

    private long item(long sku, int quantity, long amount) {
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(amount).price(amount).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order item = order(OrderLevel.ITEM, quantity, amount);
        item.setParentOrderId(shop);
        item.setPayOrderId(pay);
        item.setSnapshotId(snapshot.getId());
        item.setSkuId(sku);
        item.setHqSkuId(99L);
        assertThat(orders.insertItemOrder(item)).isOne();
        return item.getId();
    }

    private Order order(OrderLevel level, int quantity, long amount) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(90L);
        order.setLocationId(WAREHOUSE);
        order.setFulfillmentType("PICKUP");
        order.setQuantity(quantity);
        order.setGoodsAmount(amount);
        order.setPromotionAmount(0L);
        order.setPointsUsed(0);
        order.setPointsAmount(0L);
        order.setFreightAmount(0L);
        order.setPayAmount(amount);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }
}
