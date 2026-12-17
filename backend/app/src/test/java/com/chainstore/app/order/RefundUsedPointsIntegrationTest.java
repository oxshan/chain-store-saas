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
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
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
import com.chainstore.order.service.RefundUsedPointsService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.Callable;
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
class RefundUsedPointsIntegrationTest extends IntegrationTest {

    private static final long LOCATION = 21;
    private static final long CUSTOMER = 22;

    @Autowired private SnowflakeIdGenerator ids;
    @Autowired private OrderNoGenerator numbers;
    @Autowired private Clock clock;
    @Autowired private MemberApi members;
    @Autowired private PointsApi points;
    @Autowired private OrderMapper orders;
    @Autowired private ItemSnapshotMapper snapshots;
    @Autowired private AfterSaleMapper sales;
    @Autowired private AfterSaleItemMapper lines;
    @Autowired private OrderAfterSaleService afterSales;
    @Autowired private RefundUsedPointsService refunds;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcClient jdbc;

    private long merchant;
    private long member;
    private long pay;
    private long shop;
    private long first;
    private long other;
    private String shopNo;

    @BeforeEach
    void deductOriginalPoints() {
        merchant = ids.nextId();
        MerchantContext.runAs(merchant, () -> {
            member = members.ensureMember(CUSTOMER);
            assertThat(jdbc.sql("UPDATE mbr_member SET points_balance = 12 WHERE id = ?")
                    .param(member).update()).isOne();
            Order payment = order(OrderLevel.PAY, 4, 12);
            pay = payment.getId();
            assertThat(orders.insertPayOrder(payment)).isOne();
            Order parent = order(OrderLevel.SHOP, 4, 12);
            parent.setParentOrderId(pay);
            parent.setPayOrderId(pay);
            shop = parent.getId();
            shopNo = parent.getOrderNo();
            assertThat(orders.insertShopOrder(parent)).isOne();
            first = item(3, 10);
            other = item(1, 2);
            var deduction = points.use(member, 12, shopNo);
            assertThat(deduction.getChangePoints()).isEqualTo(-12);
            assertThat(deduction.getBalanceAfter()).isZero();
        });
    }

    @Test
    void returnsOnlyPersistedSharesIncludingRemainderAndLeavesOtherReservationAlone() {
        MerchantContext.runAs(merchant, () -> {
            long pending = request(other, 2);
            long initial = request(first, 3);
            assertThat(success(initial)).isOne();
            assertThat(success(initial)).isZero();
            assertBalance(3, 1);
            assertThat(success(request(first, 3))).isOne();
            assertBalance(6, 2);
            assertThat(success(request(first, 4))).isOne();
            assertBalance(10, 3);
            assertThat(success(pending)).isOne();
            assertThat(success(initial)).isZero();
            assertBalance(12, 4);
            assertThat(jdbc.sql("""
                    SELECT change_points FROM mbr_points_ledger
                    WHERE member_id = ? AND biz_type = 'USE_RETURN' AND biz_no = ?
                    """).params(member, "AFTER_SALE:" + initial).query(Integer.class).list()).containsExactly(3);
        });
    }

    @Test
    void rejectsPendingUnsynchronizedAndTamperedHistoryBeforePosting() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(first, 3);
            reject(ORDER_STATUS_CONFLICT, () -> restore(LOCATION, CUSTOMER, sale));
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(transaction -> {
                assertThat(mark(sale)).isOne();
                refunds.restore(shop, LOCATION, CUSTOMER, sale);
            }));
            assertBalance(0, 0);
            assertThat(success(sale)).isOne();
            long next = request(first, 3);
            jdbc.sql("UPDATE ord_after_sale_item SET refund_points = 8 WHERE after_sale_id = ?").param(next).update();
            reject(ORDER_STATUS_CONFLICT, () -> success(next));
            jdbc.sql("UPDATE ord_after_sale SET refund_points = 8 WHERE id = ?").param(next).update();
            reject(ORDER_STATUS_CONFLICT, () -> restore(LOCATION, CUSTOMER, sale));
            assertBalance(3, 1);
        });
    }

    @Test
    void hidesOtherTenantLocationCustomerAndSaleAndRejectsChangedMember() {
        long sale = MerchantContext.callAs(merchant, () -> request(first, 3));
        MerchantContext.runAs(ids.nextId(), () ->
                reject(ORDER_NOT_FOUND, () -> restore(LOCATION, CUSTOMER, sale)));
        MerchantContext.runAs(merchant, () -> {
            assertThatThrownBy(() -> refunds.restore(shop, LOCATION, CUSTOMER, sale))
                    .isInstanceOf(IllegalTransactionStateException.class);
            reject(ORDER_NOT_FOUND, () -> restore(LOCATION + 1, CUSTOMER, sale));
            reject(ORDER_NOT_FOUND, () -> restore(LOCATION, CUSTOMER + 1, sale));
            reject(ORDER_NOT_FOUND, () -> restore(LOCATION, CUSTOMER, ids.nextId()));
            long stranger = members.ensureMember(CUSTOMER + 1);
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id = ?").params(stranger, first).update();
            reject(ORDER_STATUS_CONFLICT, () -> success(sale));
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE member_id = ?").params(stranger, member).update();
            reject(ORDER_STATUS_CONFLICT, () -> success(sale));
            assertBalance(0, 0);
            assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                    .param(stranger).query(Integer.class).single()).isZero();
        });
    }

    @Test
    void cancellationUsesDifferentKeyAndWrongDuplicateRollsBackSuccess() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(first, 3);
            points.returnUsed(member, 1, shopNo);
            assertThat(success(sale)).isOne();
            assertBalance(4, 2);
            long next = request(first, 3);
            points.returnUsed(member, 1, "AFTER_SALE:" + next);
            reject(ORDER_STATUS_CONFLICT, () -> success(next));
            assertThat(orders.selectItemOrderById(first, LOCATION).getRefundedQuantity()).isOne();
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER)).filteredOn(row -> row.getId() == next)
                    .extracting(AfterSale::getStatus).containsExactly(AfterSaleStatus.REFUNDING);
            assertBalance(5, 3);
        });
    }

    @Test
    void pointsOverflowRollsBackSuccessAndAllowsRetryAfterBalanceCorrection() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(first, 3);
            jdbc.sql("UPDATE mbr_member SET points_balance = ? WHERE id = ?")
                    .params(Integer.MAX_VALUE, member).update();
            assertThatThrownBy(() -> success(sale)).isInstanceOf(ArithmeticException.class);
            assertBalance(Integer.MAX_VALUE, 0);
            assertThat(orders.selectItemOrderById(first, LOCATION).getRefundedQuantity()).isZero();
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER).getFirst().getStatus())
                    .isEqualTo(AfterSaleStatus.REFUNDING);
            jdbc.sql("UPDATE mbr_member SET points_balance = 0 WHERE id = ?").param(member).update();
            assertThat(success(sale)).isOne();
            assertBalance(3, 1);
        });
    }

    @Test
    void outerFailureRollsBackLedgerBalanceAndSuccessThenRetryWorks() {
        MerchantContext.runAs(merchant, () -> {
            long sale = request(first, 3);
            transactions.executeWithoutResult(transaction -> {
                assertThat(success(sale)).isOne();
                assertBalance(3, 1);
                transaction.setRollbackOnly();
            });
            assertBalance(0, 0);
            assertThat(orders.selectItemOrderById(first, LOCATION).getRefundedQuantity()).isZero();
            assertThat(success(sale)).isOne();
            assertBalance(3, 1);
        });
    }

    @Test
    void concurrentZeroCashCallbacksPostOnce() throws Exception {
        long sale = MerchantContext.callAs(merchant, () -> request(first, 3));
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> success(sale));
        };
        try {
            var left = pool.submit(callback);
            var right = pool.submit(callback);
            assertThat(left.get(15, TimeUnit.SECONDS) + right.get(15, TimeUnit.SECONDS)).isOne();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertBalance(3, 1);
    }

    private void assertBalance(int balance, int count) {
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(member).query(Integer.class).single()).isEqualTo(balance);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'USE_RETURN'")
                .param(member).query(Integer.class).single()).isEqualTo(count);
    }

    private void reject(OrderErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private void restore(long location, long customer, long sale) {
        transactions.executeWithoutResult(transaction -> refunds.restore(shop, location, customer, sale));
    }

    private int success(long sale) {
        return transactions.execute(transaction -> {
            afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
            int changed = mark(sale);
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            refunds.restore(shop, LOCATION, CUSTOMER, sale);
            return changed;
        });
    }

    private int mark(long sale) {
        return sales.markRefunded(sale, shop, LOCATION, LocalDateTime.now(clock), null);
    }

    private long request(long item, int share) {
        return transactions.execute(transaction -> {
            afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(LOCATION);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("未取货");
            sale.setRefundAmount(0L);
            sale.setRefundPoints(share);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(item);
            line.setQuantity(1);
            line.setRefundAmount(0L);
            line.setRefundPoints(share);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            return sale.getId();
        });
    }

    private long item(int quantity, int used) {
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(10L).price(10L).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order item = order(OrderLevel.ITEM, quantity, used);
        item.setParentOrderId(shop);
        item.setPayOrderId(pay);
        item.setSnapshotId(snapshot.getId());
        item.setSkuId(ids.nextId());
        assertThat(orders.insertItemOrder(item)).isOne();
        return item.getId();
    }

    private Order order(OrderLevel level, int quantity, int used) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(member);
        order.setLocationId(LOCATION);
        order.setFulfillmentType("PICKUP");
        order.setQuantity(quantity);
        order.setGoodsAmount((long) used);
        order.setPromotionAmount(0L);
        order.setPointsUsed(used);
        order.setPointsAmount((long) used);
        order.setFreightAmount(0L);
        order.setPayAmount(0L);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }
}
