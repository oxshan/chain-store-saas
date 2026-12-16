package com.chainstore.app.order;

import static com.chainstore.common.tenant.MerchantContext.runAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.convert.CartOptionConvert;
import com.chainstore.order.mapper.CartItemMapper;
import com.chainstore.order.model.CartItem;
import com.chainstore.order.service.CartCheckoutService;
import com.chainstore.product.api.dto.SellableSku;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@Timeout(30)
class CartCheckoutIntegrationTest extends IntegrationTest {

    private static final AtomicLong MERCHANTS = new AtomicLong(11127800);
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-16T12:00:00");
    private static final String OPTIONS = """
            [{"name":"留言","type":"TEXT","occurrence":0,"value":"生日快乐"}]""";
    private final long merchant = MERCHANTS.incrementAndGet();
    private final long first = merchant * 100;
    private final long second = first + 1;
    private final long customer = 42;

    @Autowired
    CartCheckoutService checkout;
    @Autowired
    CartItemMapper carts;
    @Autowired
    TransactionTemplate transactions;

    @Test
    void directPurchaseKeepsCartAndCheckoutConsumesOnlyItsGroup() {
        runAs(merchant, () -> {
            CheckoutItemBO item = add(first, 10, OPTIONS);
            CheckoutItemBO other = add(second, 10, "[]");
            CheckoutItemBO third = add(first + 2, 20, "[]");
            CheckoutItemBO another = add(first + 3, 30, "[]");
            carts.updateItem(customer, first + 2, null, false, NOW);
            consume(new CheckoutItemBO(null, item.getSku(), 2, item.getOptions()));
            assertThat(carts.listByCustomer(customer)).hasSize(4);
            consume(another, item);
            assertThat(carts.listByCustomer(customer)).extracting(CartItem::getId)
                    .containsExactly(third.getCartItemId(), other.getCartItemId());
            assertThat(carts.selectById(second).getSelected()).isTrue();
            assertThat(carts.selectById(first + 2).getSelected()).isFalse();
        });
    }

    @Test
    void refusesWrongOwnerMissingContextAndMissingTransaction() {
        runAs(merchant, () -> {
            CheckoutItemBO item = add(first, 10, "[]");
            assertThatThrownBy(() -> checkout.consume(customer, List.of(item)))
                    .isInstanceOf(IllegalTransactionStateException.class);
            runAs(merchant + 1000, () -> reject(() -> consume(item)));
            reject(() -> transactions.executeWithoutResult(status -> checkout.consume(customer + 1, List.of(item))));
            assertThat(carts.selectById(first).getQty()).isEqualTo(2);
        });
        assertThatThrownBy(() -> consume(line(first, 10, "[]")))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void rejectsMismatchedContentsAndDuplicateIdsAndRollsBackAfterConsumption() {
        runAs(merchant, () -> {
            CheckoutItemBO item = add(first, 10, OPTIONS);
            reject(() -> consume(item, item));
            reject(() -> consume(line(first, 11, OPTIONS)));
            reject(() -> consume(line(first, 10, OPTIONS.replace("生日快乐", "新年快乐"))));
            transactions.executeWithoutResult(status -> {
                checkout.consume(customer, List.of(item));
                assertThat(carts.selectById(first)).isNull();
                status.setRollbackOnly();
            });
            assertThat(carts.selectById(first).getQty()).isEqualTo(2);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"quantity", "increment", "unselect", "delete"})
    void currentReadDetectsCommittedChangesAndRollsBackEarlierWrites(String change) {
        runAs(merchant, () -> {
            CheckoutItemBO item = add(first, 10, "[]");
            CheckoutItemBO changed = add(second, 20, "[]");
            var executor = Executors.newSingleThreadExecutor();
            try {
                reject(() -> transactions.executeWithoutResult(status -> {
                    assertThat(carts.listByCustomer(customer)).hasSize(2);
                    CompletableFuture.runAsync(() -> runAs(merchant, () -> {
                        switch (change) {
                            case "quantity" -> carts.updateItem(customer, second, 3, null, NOW);
                            case "increment" -> add(first + 3, 20, "[]");
                            case "unselect" -> carts.updateItem(customer, second, null, false, NOW);
                            case "delete" -> carts.deleteItems(customer, List.of(second));
                            default -> throw new AssertionError(change);
                        }
                    }), executor).orTimeout(10, TimeUnit.SECONDS).join();
                    add(first + 2, 30, "[]");
                    checkout.consume(customer, List.of(item, changed));
                }));
            } finally {
                executor.shutdownNow();
            }
            assertThat(carts.selectById(first + 2)).isNull();
            assertThat(carts.selectById(first).getQty()).isEqualTo(2);
            CartItem row = carts.selectById(second);
            switch (change) {
                case "quantity" -> assertThat(row.getQty()).isEqualTo(3);
                case "increment" -> assertThat(row.getQty()).isEqualTo(4);
                case "unselect" -> assertThat(row.getSelected()).isFalse();
                case "delete" -> assertThat(row).isNull();
            }
        });
    }

    private void consume(CheckoutItemBO... items) {
        transactions.executeWithoutResult(status -> checkout.consume(customer, List.of(items)));
    }

    private void reject(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(BizException.class)
                .extracting("errorCode").isEqualTo(OrderErrorCode.CART_ITEM_NOT_FOUND);
    }

    private CheckoutItemBO add(long id, long sku, String options) {
        CartItem row = new CartItem();
        row.setId(id);
        row.setCustomerId(customer);
        row.setHqProductId(1L);
        row.setHqSkuId(sku);
        row.setQty(2);
        row.setOptionsJson(options);
        row.setOptionsHash(CartOptionConvert.hash(options));
        row.setCreatedAt(NOW);
        row.setUpdatedAt(NOW);
        carts.addOrIncrement(row);
        return line(id, sku, options);
    }

    private CheckoutItemBO line(long id, long sku, String options) {
        SellableSku resolved = SellableSku.builder().hqProductId(1L).hqSkuId(sku).skuId(sku + 100).build();
        return new CheckoutItemBO(id, resolved, 2, CartOptionConvert.read(options));
    }
}
