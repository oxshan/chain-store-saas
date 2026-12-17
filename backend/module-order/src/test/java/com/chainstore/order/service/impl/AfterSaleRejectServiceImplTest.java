package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.AfterSaleRejectMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AfterSaleRejectServiceImplTest {
    private final AfterSaleRejectMapper rejections = mock(AfterSaleRejectMapper.class);
    private final OrderAfterSaleService reviews = mock(OrderAfterSaleService.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final AfterSaleRejectServiceImpl service = new AfterSaleRejectServiceImpl(
            rejections, reviews, sales, logs, mock(SnowflakeIdGenerator.class), clock);

    @BeforeEach
    void setup() {
        StaffContext.set(new StaffAccess(1, 2, "STORE_MANAGER", false, Set.of(3L), Set.of("after-sale:manage")));
        Order shop = new Order();
        shop.setId(4L);
        shop.setLocationId(3L);
        shop.setCustomerId(5L);
        when(rejections.findShop(6)).thenReturn(shop);
    }

    @AfterEach
    void clear() {
        StaffContext.clear();
    }

    @Test
    void missingLockedSaleIsNotFound() {
        assertThatThrownBy(() -> service.rejectReceipt(6, "包裹破损"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_NOT_FOUND);
        var sequence = inOrder(reviews, sales);
        sequence.verify(reviews).lockAndReview(4, 3, 5);
        sequence.verify(sales).selectForUpdate(6, 4, 3);
        sequence.verifyNoMoreInteractions();
        verifyNoInteractions(logs);
    }

    @Test
    void conditionalUpdateMissStopsBeforeSyncAndAudit() {
        AfterSale sale = new AfterSale();
        sale.setLocationId(3L);
        sale.setType(AfterSaleType.RETURN_REFUND);
        sale.setStatus(AfterSaleStatus.PENDING_REVIEW);
        when(sales.selectForUpdate(6, 4, 3)).thenReturn(sale);
        assertThatThrownBy(() -> service.reject(6, "不符合条件"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_STATUS_CONFLICT);
        var sequence = inOrder(reviews, sales, rejections);
        sequence.verify(reviews).lockAndReview(4, 3, 5);
        sequence.verify(sales).selectForUpdate(6, 4, 3);
        sequence.verify(rejections).reject(sale, 1, "不符合条件", LocalDateTime.now(clock));
        sequence.verifyNoMoreInteractions();
        verifyNoInteractions(logs);
    }
}
