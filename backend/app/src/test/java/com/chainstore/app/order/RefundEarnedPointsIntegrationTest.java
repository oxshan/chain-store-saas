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
import com.chainstore.order.service.RefundEarnedPointsService;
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
class RefundEarnedPointsIntegrationTest extends IntegrationTest {

    private static final long LOCATION = 31;
    private static final long CUSTOMER = 32;
    private static final LocalDateTime REFUNDED_AT = LocalDateTime.of(2026, 12, 18, 12, 0);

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
    @Autowired private RefundEarnedPointsService refunds;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcClient jdbc;

    private long merchant;
    private long member;

    @BeforeEach
    void prepareMerchant() {
        merchant = ids.nextId();
        ensureMerchant(merchant);
        member = MerchantContext.callAs(merchant, () -> members.ensureMember(CUSTOMER));
    }

    @Test
    void singleFullRefundRevokesAllOriginalEarnedPoints() {
        MerchantContext.runAs(merchant, () -> {
            Fixture fixture = createOrder(1000L, 1, 1000L, 0, 0L);
            assertThat(points.earn(member, 1000L, fixture.payNo()).getChangePoints()).isEqualTo(10);
            long sale = request(fixture.shop(), fixture.firstItem(), 1, 1000L);

            assertThat(settle(fixture.shop(), sale, REFUNDED_AT)).isEqualTo(10);
            assertBalance(0, 1);
            assertThat(jdbc.sql("""
                    SELECT change_points, balance_after FROM mbr_points_ledger
                    WHERE member_id = ? AND biz_type = 'EARN_REVOKE' AND biz_no = ?
                    """).params(member, "AFTER_SALE:" + sale).query().singleRow())
                    .containsEntry("change_points", -10)
                    .containsEntry("balance_after", 0);
        });
    }

    @Test
    void partialRefundsConserveRemainderAndSortDeterministicallyOnSameTimestamp() {
        MerchantContext.runAs(merchant, () -> {
            // 1. payAmount = 1000 得 10 分，333 / 333 / 334 分三笔依次扣回 3 / 3 / 4（尾差守恒）。
            Fixture split = createOrder(1000L, 3, 1000L, 0, 0L);
            assertThat(points.earn(member, 1000L, split.payNo()).getChangePoints()).isEqualTo(10);

            long s1 = request(split.shop(), split.firstItem(), 1, 333L);
            assertThat(settle(split.shop(), s1, REFUNDED_AT)).isEqualTo(3);
            assertBalance(7, 1);

            long s2 = request(split.shop(), split.firstItem(), 1, 333L);
            assertThat(settle(split.shop(), s2, REFUNDED_AT.plusMinutes(1))).isEqualTo(3);
            assertBalance(4, 2);

            long s3 = request(split.shop(), split.firstItem(), 1, 334L);
            assertThat(settle(split.shop(), s3, REFUNDED_AT.plusMinutes(2))).isEqualTo(4);
            assertBalance(0, 3);

            // 重放最早一笔退款仍返回首次实际扣减量，不重复扣分。
            assertThat(revokeInTx(split.shop(), LOCATION, CUSTOMER, s1)).isEqualTo(3);
            assertBalance(0, 3);

            // 2. refundedAt 相同时按 id ASC 确定性排序：payAmount = 300 得 3 分（先改为 2 分），三笔各退 100 依次扣 0 / 1 / 1。
            Fixture tie = createOrder(300L, 3, 300L, 0, 0L);
            assertThat(points.earn(member, 200L, tie.payNo()).getChangePoints()).isEqualTo(2);
            long t1 = request(tie.shop(), tie.firstItem(), 1, 100L);
            assertThat(markAndSync(tie.shop(), t1, REFUNDED_AT)).isOne();
            long t2 = request(tie.shop(), tie.firstItem(), 1, 100L);
            assertThat(markAndSync(tie.shop(), t2, REFUNDED_AT)).isOne();
            long t3 = request(tie.shop(), tie.firstItem(), 1, 100L);
            assertThat(markAndSync(tie.shop(), t3, REFUNDED_AT)).isOne();
            assertThat(t1).isLessThan(t2);
            assertThat(t2).isLessThan(t3);

            // 刻意乱序调用 revoke（先 t3，再 t1，再 t2），结果仍按 (refundedAt ASC, id ASC) 确定性分配。
            assertThat(revokeInTx(tie.shop(), LOCATION, CUSTOMER, t3)).isEqualTo(1);
            assertThat(revokeInTx(tie.shop(), LOCATION, CUSTOMER, t1)).isZero();
            assertThat(revokeInTx(tie.shop(), LOCATION, CUSTOMER, t2)).isEqualTo(1);
            assertBalance(0, 5);
        });
    }

    @Test
    void zeroCashLineOnPositivePayOrderRequiresOriginalEarnedThenSkipsRevoke() {
        MerchantContext.runAs(merchant, () -> {
            Fixture fixture = createOrder(1000L, 1, 1000L, 1, 0L);
            long zeroSale = request(fixture.shop(), fixture.secondItem(), 1, 0L);
            assertThat(markAndSync(fixture.shop(), zeroSale, REFUNDED_AT)).isOne();

            // 缺少原支付赠分时必须报错，严禁静默跳过。
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, zeroSale));
            assertBalance(0, 0);

            // 补齐原支付赠分后，0 现金售后行返回 0 且不产生 EARN_REVOKE 流水。
            assertThat(points.earn(member, 1000L, fixture.payNo()).getChangePoints()).isEqualTo(10);
            assertThat(revokeInTx(fixture.shop(), LOCATION, CUSTOMER, zeroSale)).isZero();
            assertBalance(10, 0);
        });
    }

    @Test
    void zeroPayOrderSkipsWhenOriginalEmptyOrZeroAndRejectsPositiveOriginal() {
        MerchantContext.runAs(merchant, () -> {
            Fixture fixture = createOrder(0L, 1, 0L, 0, 0L);
            long sale = request(fixture.shop(), fixture.firstItem(), 1, 0L);
            assertThat(markAndSync(fixture.shop(), sale, REFUNDED_AT)).isOne();

            // 原赠分为空：返回 0，不写 EARN_REVOKE 流水。
            assertThat(revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale)).isZero();
            assertBalance(0, 0);

            // 原赠分为 0：返回 0，不写 EARN_REVOKE 流水。
            assertThat(points.earn(member, 0L, fixture.payNo()).getChangePoints()).isZero();
            assertThat(revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale)).isZero();
            assertBalance(0, 0);

            // 异常存在正原赠分：拒绝。
            Fixture corrupt = createOrder(0L, 1, 0L, 0, 0L);
            assertThat(points.earn(member, 500L, corrupt.payNo()).getChangePoints()).isEqualTo(5);
            long corruptSale = request(corrupt.shop(), corrupt.firstItem(), 1, 0L);
            assertThat(markAndSync(corrupt.shop(), corruptSale, REFUNDED_AT)).isOne();
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(corrupt.shop(), LOCATION, CUSTOMER, corruptSale));
            assertBalance(5, 0);
        });
    }

    @Test
    void positivePayOrderWithoutOriginalEarnedRejectsWithConflict() {
        MerchantContext.runAs(merchant, () -> {
            Fixture fixture = createOrder(1000L, 1, 1000L, 0, 0L);
            long sale = request(fixture.shop(), fixture.firstItem(), 1, 1000L);
            assertThat(markAndSync(fixture.shop(), sale, REFUNDED_AT)).isOne();

            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));
            assertBalance(0, 0);

            // 正实付单但原支付赠分为 0（例如实付 50 分、1 分/元）：核对通过并返回 0，不写 EARN_REVOKE 流水。
            Fixture small = createOrder(50L, 1, 50L, 0, 0L);
            assertThat(points.earn(member, 50L, small.payNo()).getChangePoints()).isZero();
            long smallSale = request(small.shop(), small.firstItem(), 1, 50L);
            assertThat(markAndSync(small.shop(), smallSale, REFUNDED_AT)).isOne();
            assertThat(revokeInTx(small.shop(), LOCATION, CUSTOMER, smallSale)).isZero();
            assertBalance(0, 0);
        });
    }

    @Test
    void insufficientBalanceClampsToZeroAndKeepsIdempotentReplayResult() {
        MerchantContext.runAs(merchant, () -> {
            Fixture fixture = createOrder(1000L, 2, 1000L, 0, 0L);
            assertThat(points.earn(member, 1000L, fixture.payNo()).getChangePoints()).isEqualTo(10);
            // 先消费 7 分，仅剩 3 分余额。
            assertThat(points.use(member, 7, "CONSUME:" + fixture.payNo()).getBalanceAfter()).isEqualTo(3);

            long firstSale = request(fixture.shop(), fixture.firstItem(), 1, 500L);
            // 应撤回 5 分，余额仅 3 分 -> 扣到 0，返回实际扣减 3。
            assertThat(settle(fixture.shop(), firstSale, REFUNDED_AT)).isEqualTo(3);
            assertBalance(0, 1);
            assertThat(jdbc.sql("""
                    SELECT change_points, balance_after, remark FROM mbr_points_ledger
                    WHERE member_id = ? AND biz_type = 'EARN_REVOKE' AND biz_no = ?
                    """).params(member, "AFTER_SALE:" + firstSale).query().singleRow())
                    .containsEntry("change_points", -3)
                    .containsEntry("balance_after", 0)
                    .extractingByKey("remark").asString().contains("差额 2");

            // 余额已为 0 时继续退第二笔（应撤回 5 分）-> 实际扣减 0，余额保持 0。
            long secondSale = request(fixture.shop(), fixture.firstItem(), 1, 500L);
            assertThat(settle(fixture.shop(), secondSale, REFUNDED_AT.plusMinutes(1))).isZero();
            assertBalance(0, 2);

            // 即使会员后续新获积分，重放 firstSale 仍返回首次记录的 3，不二次扣分。
            assertThat(points.earn(member, 1000L, numbers.next()).getBalanceAfter()).isEqualTo(10);
            assertThat(revokeInTx(fixture.shop(), LOCATION, CUSTOMER, firstSale)).isEqualTo(3);
            assertBalance(10, 2);
        });
    }

    @Test
    void idempotentReplayAndConcurrentCallbacksRevokeOnce() throws Exception {
        Fixture fixture = MerchantContext.callAs(merchant, () -> {
            Fixture created = createOrder(1000L, 1, 1000L, 0, 0L);
            assertThat(points.earn(member, 1000L, created.payNo()).getChangePoints()).isEqualTo(10);
            return created;
        });
        long sale = MerchantContext.callAs(merchant, () -> request(fixture.shop(), fixture.firstItem(), 1, 1000L));

        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<Integer> callback = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return MerchantContext.callAs(merchant, () -> settle(fixture.shop(), sale, REFUNDED_AT));
        };
        try {
            var left = pool.submit(callback);
            var right = pool.submit(callback);
            assertThat(left.get(15, TimeUnit.SECONDS)).isEqualTo(10);
            assertThat(right.get(15, TimeUnit.SECONDS)).isEqualTo(10);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        MerchantContext.runAs(merchant, () -> {
            assertThat(revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale)).isEqualTo(10);
            assertBalance(0, 1);
        });
    }

    @Test
    void rejectsCrossTenantLocationCustomerAndInvalidStates() {
        Fixture fixture = MerchantContext.callAs(merchant, () -> {
            Fixture created = createOrder(1000L, 2, 1000L, 0, 0L);
            assertThat(points.earn(member, 1000L, created.payNo()).getChangePoints()).isEqualTo(10);
            return created;
        });
        long sale = MerchantContext.callAs(merchant, () -> request(fixture.shop(), fixture.firstItem(), 1, 500L));

        // 1. 跨商户隔离：另一商户不可见且不扣分。
        long otherMerchant = ids.nextId();
        ensureMerchant(otherMerchant);
        MerchantContext.runAs(otherMerchant, () ->
                reject(ORDER_NOT_FOUND, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale)));

        MerchantContext.runAs(merchant, () -> {
            // 2. 跨门店 / 跨顾客 / 不存在的售后单。
            reject(ORDER_NOT_FOUND, () -> revokeInTx(fixture.shop(), LOCATION + 1, CUSTOMER, sale));
            reject(ORDER_NOT_FOUND, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER + 1, sale));
            reject(ORDER_NOT_FOUND, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, ids.nextId()));

            // 3. 非 REFUNDED 状态（REFUNDING）。
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));

            // 4. 仅 markRefunded 未同步 SHOP / ITEM 逆向状态。
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(tx -> {
                assertThat(sales.markRefunded(sale, fixture.shop(), LOCATION, REFUNDED_AT, null)).isOne();
                refunds.revoke(fixture.shop(), LOCATION, CUSTOMER, sale);
            }));

            // 5. 正常 markRefunded + synchronize 后，校验缺失 refunded_at、超额退款、memberId 篡改及错误重放流水。
            assertThat(markAndSync(fixture.shop(), sale, REFUNDED_AT)).isOne();

            jdbc.sql("UPDATE ord_after_sale SET refunded_at = NULL WHERE id = ?").param(sale).update();
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));
            jdbc.sql("UPDATE ord_after_sale SET refunded_at = ? WHERE id = ?").params(REFUNDED_AT, sale).update();

            jdbc.sql("UPDATE ord_after_sale SET refund_amount = 1500 WHERE id = ?").param(sale).update();
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));
            jdbc.sql("UPDATE ord_after_sale SET refund_amount = 500 WHERE id = ?").param(sale).update();

            long stranger = members.ensureMember(CUSTOMER + 1);
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id = ?").params(stranger, fixture.firstItem()).update();
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id = ?").params(member, fixture.firstItem()).update();

            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id IN (?, ?, ?)")
                    .params(stranger, fixture.pay(), fixture.shop(), fixture.firstItem()).update();
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));
            jdbc.sql("UPDATE ord_order SET member_id = ? WHERE id IN (?, ?, ?)")
                    .params(member, fixture.pay(), fixture.shop(), fixture.firstItem()).update();

            assertBalance(10, 0);

            // 6. 预埋与应撤回金额不符且余额未清零的错误同 bizNo 流水，必须拒绝。
            points.revokeEarned(member, 1, "AFTER_SALE:" + sale);
            reject(ORDER_STATUS_CONFLICT, () -> revokeInTx(fixture.shop(), LOCATION, CUSTOMER, sale));
            assertBalance(9, 1);
        });
    }

    @Test
    void enforcesMandatoryTransactionAndOuterRollbackAllowsRetry() {
        MerchantContext.runAs(merchant, () -> {
            Fixture fixture = createOrder(1000L, 1, 1000L, 0, 0L);
            assertThat(points.earn(member, 1000L, fixture.payNo()).getChangePoints()).isEqualTo(10);
            long sale = request(fixture.shop(), fixture.firstItem(), 1, 1000L);

            // 无外层事务调用因 Propagation.MANDATORY 失败。
            assertThatThrownBy(() -> refunds.revoke(fixture.shop(), LOCATION, CUSTOMER, sale))
                    .isInstanceOf(IllegalTransactionStateException.class);

            // 外层事务回滚后，售后退款与积分扣回一并回滚，重试成功。
            transactions.executeWithoutResult(tx -> {
                assertThat(settle(fixture.shop(), sale, REFUNDED_AT)).isEqualTo(10);
                assertBalance(0, 1);
                tx.setRollbackOnly();
            });
            assertBalance(10, 0);
            assertThat(orders.selectItemOrderById(fixture.firstItem(), LOCATION).getRefundedQuantity()).isZero();

            assertThat(settle(fixture.shop(), sale, REFUNDED_AT)).isEqualTo(10);
            assertBalance(0, 1);
        });
    }

    private void assertBalance(int balance, int revokeCount) {
        assertThat(jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?")
                .param(member).query(Integer.class).single()).isEqualTo(balance);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'EARN_REVOKE'")
                .param(member).query(Integer.class).single()).isEqualTo(revokeCount);
    }

    private void reject(OrderErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private int revokeInTx(long shopId, long locationId, long customerId, long saleId) {
        return transactions.execute(tx -> refunds.revoke(shopId, locationId, customerId, saleId));
    }

    private int settle(long shopId, long saleId, LocalDateTime refundedAt) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shopId, LOCATION, CUSTOMER);
            sales.markRefunded(saleId, shopId, LOCATION, refundedAt, null);
            afterSales.synchronize(shopId, LOCATION, CUSTOMER);
            return refunds.revoke(shopId, LOCATION, CUSTOMER, saleId);
        });
    }

    private int markAndSync(long shopId, long saleId, LocalDateTime refundedAt) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shopId, LOCATION, CUSTOMER);
            int changed = sales.markRefunded(saleId, shopId, LOCATION, refundedAt, null);
            afterSales.synchronize(shopId, LOCATION, CUSTOMER);
            return changed;
        });
    }

    private long request(long shopId, long itemId, int qty, long refundAmount) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shopId, LOCATION, CUSTOMER);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shopId);
            sale.setLocationId(LOCATION);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("退款测试");
            sale.setRefundAmount(refundAmount);
            sale.setRefundPoints(0);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(itemId);
            line.setQuantity(qty);
            line.setRefundAmount(refundAmount);
            line.setRefundPoints(0);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shopId, LOCATION)).isOne();
            afterSales.synchronize(shopId, LOCATION, CUSTOMER);
            return sale.getId();
        });
    }

    private Fixture createOrder(long payAmount, int firstQty, long firstPayAmount, int secondQty, long secondPayAmount) {
        int totalQty = firstQty + secondQty;
        Order payOrder = order(OrderLevel.PAY, totalQty, payAmount);
        assertThat(orders.insertPayOrder(payOrder)).isOne();
        Order shopOrder = order(OrderLevel.SHOP, totalQty, payAmount);
        shopOrder.setParentOrderId(payOrder.getId());
        shopOrder.setPayOrderId(payOrder.getId());
        assertThat(orders.insertShopOrder(shopOrder)).isOne();
        long firstItem = insertItem(payOrder.getId(), shopOrder.getId(), firstQty, firstPayAmount);
        long secondItem = secondQty > 0
                ? insertItem(payOrder.getId(), shopOrder.getId(), secondQty, secondPayAmount) : 0L;
        return new Fixture(payOrder.getId(), payOrder.getOrderNo(), shopOrder.getId(), firstItem, secondItem);
    }

    private long insertItem(long payId, long shopId, int qty, long payAmount) {
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(Math.max(10L, payAmount)).price(Math.max(10L, payAmount))
                .sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order item = order(OrderLevel.ITEM, qty, payAmount);
        item.setParentOrderId(shopId);
        item.setPayOrderId(payId);
        item.setSnapshotId(snapshot.getId());
        item.setSkuId(ids.nextId());
        assertThat(orders.insertItemOrder(item)).isOne();
        return item.getId();
    }

    private Order order(OrderLevel level, int quantity, long payAmount) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(member);
        order.setLocationId(LOCATION);
        order.setFulfillmentType("EXPRESS");
        order.setQuantity(quantity);
        order.setGoodsAmount(payAmount);
        order.setPromotionAmount(0L);
        order.setPointsUsed(0);
        order.setPointsAmount(0L);
        order.setFreightAmount(0L);
        order.setPayAmount(payAmount);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }

    private record Fixture(long pay, String payNo, long shop, long firstItem, long secondItem) {
    }
}
