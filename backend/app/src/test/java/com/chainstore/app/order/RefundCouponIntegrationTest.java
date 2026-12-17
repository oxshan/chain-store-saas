package com.chainstore.app.order;

import static com.chainstore.marketing.api.MarketingErrorCode.COUPON_STATUS_CONFLICT;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.marketing.api.MemberCouponApi;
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
import com.chainstore.order.service.RefundCouponService;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(45)
class RefundCouponIntegrationTest extends IntegrationTest {

    private static final long LOCATION = 82;
    private static final long CUSTOMER = 71;

    @Autowired RefundCouponService refunds;
    @Autowired OrderAfterSaleService afterSales;
    @Autowired MemberCouponApi coupons;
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
    private long coupon;
    private long shop;
    private long item;
    private LocalDateTime validEnd;

    @BeforeEach
    void prepare() {
        merchant = ids.nextId();
        coupon = ids.nextId();
        validEnd = LocalDateTime.now(clock).withNano(0).plusDays(1);
    }

    @Test
    void waitsForFinalSuccessIncludingFreightAndLeavesReusedCouponAlone() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, 8, 12, true);
            long first = request(1, 50, 4, 0);
            assertThat(success(first)).isOne();
            assertCoupon("USED", shop);
            long last = request(1, 50, 4, 12);
            replay(first);
            assertCoupon("USED", shop);
            reject(ORDER_STATUS_CONFLICT, () -> replay(last));
            assertThat(success(last)).isOne();
            assertCoupon("UNUSED", null);
            replay(first);
            assertCoupon("UNUSED", null);
            long nextShop = ids.nextId();
            transactions.executeWithoutResult(tx -> coupons.lock(CUSTOMER, coupon, nextShop));
            reject(COUPON_STATUS_CONFLICT, () -> replay(last));
            assertCoupon("LOCKED", nextShop);
            transactions.executeWithoutResult(tx -> coupons.use(coupon, nextShop));
            reject(COUPON_STATUS_CONFLICT, () -> replay(first));
            assertCoupon("USED", nextShop);
        });
    }

    @Test
    void countsFreeUnitsAndPreservesExpiredDeadline() {
        MerchantContext.runAs(merchant, () -> {
            validEnd = validEnd.minusDays(2);
            createOrder(0, 0, 0, true);
            success(request(1, 0, 0, 0));
            assertCoupon("USED", shop);
            long last = request(1, 0, 0, 0);
            success(last);
            replay(last);
            assertCoupon("EXPIRED", null);
        });
    }

    @Test
    void noCouponDoesNotRequireMarketingRecord() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, 0, 0, false);
            long sale = request(2, 100, 0, 0);
            assertThat(success(sale)).isOne();
            assertThat(orders.selectItemOrderById(item, LOCATION).getRefundedAmount()).isEqualTo(100);
            assertThat(jdbc.sql("SELECT COUNT(*) FROM mkt_member_coupon WHERE merchant_id = ?")
                    .param(merchant).query(Integer.class).single()).isZero();
        });
    }

    @Test
    void rejectsMissingFreightAndUnsynchronizedProgressThenRollsBackAndRetries() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, 8, 12, true);
            long sale = request(2, 100, 8, 0);
            reject(ORDER_STATUS_CONFLICT, () -> success(sale));
            assertCoupon("USED", shop);
            assertThat(jdbc.sql("UPDATE ord_after_sale SET refund_amount = 112 WHERE id = ?")
                    .param(sale).update()).isOne();
            reject(ORDER_STATUS_CONFLICT, () -> transactions.executeWithoutResult(tx -> {
                afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
                assertThat(mark(sale)).isOne();
                refunds.returnIfFullyRefunded(shop, LOCATION, CUSTOMER, sale);
            }));
            transactions.executeWithoutResult(tx -> {
                assertThat(success(sale)).isOne();
                assertCoupon("UNUSED", null);
                tx.setRollbackOnly();
            });
            assertCoupon("USED", shop);
            assertThat(orders.selectItemOrderById(item, LOCATION).getRefundedQuantity()).isZero();
            assertThat(sales.selectByShop(shop, LOCATION, CUSTOMER).getFirst().getStatus())
                    .isEqualTo(AfterSaleStatus.REFUNDING);
            assertThat(success(sale)).isOne();
            assertCoupon("UNUSED", null);
        });
    }

    @Test
    void requiresTransactionAndHidesForeignMerchantLocationCustomerAndSale() {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, 0, 0, true);
            long sale = request(2, 100, 0, 0);
            recordSuccess(sale);
            assertThatThrownBy(() -> refunds.returnIfFullyRefunded(shop, LOCATION, CUSTOMER, sale))
                    .isInstanceOf(IllegalTransactionStateException.class);
            MerchantContext.runAs(ids.nextId(), () -> reject(ORDER_NOT_FOUND, () -> replay(sale)));
            hidden(LOCATION + 1, CUSTOMER, sale);
            hidden(LOCATION, CUSTOMER + 1, sale);
            long original = shop;
            createOrder(100, 0, 0, false);
            hidden(LOCATION, CUSTOMER, sale);
            assertCoupon("USED", original);
        });
    }

    @ParameterizedTest
    @CsvSource({"3,100,8", "2,99,8", "2,100,7"})
    void rejectsInconsistentCumulativeHistory(int quantity, long amount, int points) {
        MerchantContext.runAs(merchant, () -> {
            createOrder(100, 8, 0, true);
            long sale = request(2, 100, 8, 0);
            recordSuccess(sale);
            assertThat(jdbc.sql("""
                    UPDATE ord_after_sale_item SET quantity = ?, refund_amount = ?, refund_points = ?
                    WHERE after_sale_id = ?
                    """).params(quantity, amount, points, sale).update()).isOne();
            assertThat(jdbc.sql("UPDATE ord_after_sale SET refund_amount = ?, refund_points = ? WHERE id = ?")
                    .params(amount, points, sale).update()).isOne();
            reject(ORDER_STATUS_CONFLICT, () -> replay(sale));
            assertCoupon("USED", shop);
        });
    }

    @Test
    void concurrentCallbacksCommitOneSuccess() throws Exception {
        long sale = MerchantContext.callAs(merchant, () -> {
            createOrder(100, 0, 0, true);
            return request(2, 100, 0, 0);
        });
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
        assertCoupon("UNUSED", null);
    }

    private void hidden(long locationId, long customerId, long sale) {
        reject(ORDER_NOT_FOUND, () -> transactions.executeWithoutResult(tx ->
                refunds.returnIfFullyRefunded(shop, locationId, customerId, sale)));
    }

    private void reject(ErrorCode code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private void replay(long sale) {
        transactions.executeWithoutResult(tx -> refunds.returnIfFullyRefunded(shop, LOCATION, CUSTOMER, sale));
    }

    private int success(long sale) {
        return transactions.execute(tx -> {
            int changed = recordSuccess(sale);
            refunds.returnIfFullyRefunded(shop, LOCATION, CUSTOMER, sale);
            return changed;
        });
    }

    private int recordSuccess(long sale) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
            int changed = mark(sale);
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            return changed;
        });
    }

    private int mark(long sale) {
        return sales.markRefunded(sale, shop, LOCATION, LocalDateTime.now(clock), null);
    }

    private void assertCoupon(String status, Long owner) {
        var row = jdbc.sql("""
                SELECT status, shop_order_id, used_at, valid_end FROM mkt_member_coupon
                WHERE id = ? AND merchant_id = ?
                """).params(coupon, merchant).query().singleRow();
        assertThat(row.get("status")).isEqualTo(status);
        assertThat(row.get("shop_order_id")).isEqualTo(owner);
        assertThat(row.get("used_at") != null).isEqualTo("USED".equals(status));
        assertThat(row.get("valid_end")).isEqualTo(validEnd);
    }

    private long request(int quantity, long cash, int points, long freight) {
        return transactions.execute(tx -> {
            afterSales.lockAndReview(shop, LOCATION, CUSTOMER);
            var sale = new AfterSale();
            sale.setId(ids.nextId());
            sale.setAfterSaleNo(numbers.next());
            sale.setShopOrderId(shop);
            sale.setLocationId(LOCATION);
            sale.setType(AfterSaleType.REFUND_ONLY);
            sale.setStatus(AfterSaleStatus.REFUNDING);
            sale.setReason("未发货");
            sale.setRefundAmount(cash + freight);
            sale.setRefundPoints(points);
            sale.setCreatedAt(LocalDateTime.now(clock));
            assertThat(sales.insertForShop(sale, CUSTOMER)).isOne();
            var line = new AfterSaleItem();
            line.setId(ids.nextId());
            line.setAfterSaleId(sale.getId());
            line.setItemOrderId(item);
            line.setQuantity(quantity);
            line.setRefundAmount(cash);
            line.setRefundPoints(points);
            line.setCreatedAt(sale.getCreatedAt());
            assertThat(lines.insertForShop(line, shop, LOCATION)).isOne();
            afterSales.synchronize(shop, LOCATION, CUSTOMER);
            return sale.getId();
        });
    }

    private void createOrder(long cash, int points, long freight, boolean withCoupon) {
        long discount = withCoupon ? 20 : 0;
        Order pay = order(OrderLevel.PAY, cash, points, freight, discount);
        assertThat(orders.insertPayOrder(pay)).isOne();
        Order parent = order(OrderLevel.SHOP, cash, points, freight, discount);
        shop = parent.getId();
        parent.setPayOrderId(pay.getId());
        parent.setParentOrderId(pay.getId());
        if (withCoupon) {
            parent.setPromotionDetail("{\"memberCouponId\":\"" + coupon + "\",\"couponAmount\":20}");
            jdbc.sql("""
                    INSERT INTO mkt_member_coupon (id, merchant_id, template_id, customer_id, member_id, status,
                        valid_start, valid_end, shop_order_id, used_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 90, 'USED', ?, ?, ?, ?, NOW(3), NOW(3))
                    """).params(coupon, merchant, ids.nextId(), CUSTOMER, validEnd.minusDays(5), validEnd,
                    shop, validEnd.minusDays(2)).update();
        }
        assertThat(orders.insertShopOrder(parent)).isOne();
        long price = parent.getGoodsAmount() / 2;
        var snapshot = ItemSnapshot.builder().md5(UUID.randomUUID().toString().replace("-", ""))
                .title("商品").imageKey("item.png").specText("标准").specJson("{}").optionsJson("[]")
                .originalPrice(price).price(price).sevenDayReturn(true).presaleLeadMinutes(0).detail("{}").build();
        assertThat(snapshots.insert(snapshot)).isOne();
        Order child = order(OrderLevel.ITEM, cash, points, 0, discount);
        item = child.getId();
        child.setParentOrderId(shop);
        child.setPayOrderId(pay.getId());
        child.setSkuId(91L);
        child.setHqSkuId(99L);
        child.setSnapshotId(snapshot.getId());
        assertThat(orders.insertItemOrder(child)).isOne();
    }

    private Order order(OrderLevel level, long cash, int points, long freight, long discount) {
        Order order = new Order();
        order.setId(ids.nextId());
        order.setOrderNo(numbers.next());
        order.setLevel(level);
        order.setCustomerId(CUSTOMER);
        order.setMemberId(90L);
        order.setLocationId(LOCATION);
        order.setFulfillmentType("EXPRESS");
        order.setQuantity(2);
        order.setGoodsAmount(cash + points + discount);
        order.setPromotionAmount(discount);
        order.setPointsUsed(points);
        order.setPointsAmount((long) points);
        order.setFreightAmount(freight);
        order.setPayAmount(cash + freight);
        order.setStatus(OrderStatus.PAID);
        order.setCreatedAt(LocalDateTime.now(clock));
        return order;
    }
}
