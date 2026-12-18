package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleApproveMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

class AfterSaleApproveServiceImplTest {
    private final AfterSaleApproveMapper approvals = mock(AfterSaleApproveMapper.class);
    private final OrderAfterSaleService reviews = mock(OrderAfterSaleService.class);
    private final AfterSaleMapper sales = mock(AfterSaleMapper.class);
    private final OrderOperateLogMapper logs = mock(OrderOperateLogMapper.class);
    private final SnowflakeIdGenerator ids = mock(SnowflakeIdGenerator.class);
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final AfterSaleApproveServiceImpl service = new AfterSaleApproveServiceImpl(
            approvals, reviews, sales, logs, ids, clock);

    @BeforeEach
    void setup() {
        StaffContext.set(new StaffAccess(1, 2, "STORE_MANAGER", false, Set.of(3L), Set.of("after-sale:manage")));
        Order shop = new Order();
        shop.setId(4L);
        shop.setLocationId(3L);
        shop.setCustomerId(5L);
        when(approvals.findShop(6)).thenReturn(shop);
    }

    @AfterEach
    void clear() {
        StaffContext.clear();
    }

    @Test
    void approvesPendingReturnRefundInLockOrderAndWritesAuditLog() {
        AfterSale sale = sale(AfterSaleType.RETURN_REFUND, AfterSaleStatus.PENDING_REVIEW, 3L);
        LocalDateTime now = LocalDateTime.now(clock);
        when(sales.selectForUpdate(6, 4, 3)).thenReturn(sale);
        when(approvals.approve(sale, 1, now)).thenReturn(1);
        when(ids.nextId()).thenReturn(99L);
        when(logs.insertShopLog(any(OrderOperateLog.class), eq(3L))).thenReturn(1);

        service.approve(6, "  上海市浦东新区张江路88号  ");

        ArgumentCaptor<OrderOperateLog> captor = ArgumentCaptor.forClass(OrderOperateLog.class);
        var sequence = inOrder(approvals, reviews, sales, logs);
        sequence.verify(approvals).findShop(6);
        sequence.verify(reviews).lockAndReview(4, 3, 5);
        sequence.verify(sales).selectForUpdate(6, 4, 3);
        sequence.verify(approvals).approve(sale, 1, now);
        sequence.verify(reviews).synchronize(4, 3, 5);
        sequence.verify(logs).insertShopLog(captor.capture(), eq(3L));
        sequence.verifyNoMoreInteractions();

        OrderOperateLog log = captor.getValue();
        assertThat(log.getId()).isEqualTo(99L);
        assertThat(log.getOrderId()).isEqualTo(4L);
        assertThat(log.getLevel()).isEqualTo(OrderLevel.SHOP);
        assertThat(log.getOperateType()).isEqualTo("APPROVE");
        assertThat(log.getOperatorType()).isEqualTo("STAFF");
        assertThat(log.getOperatorId()).isEqualTo(1L);
        assertThat(log.getFromContent()).isEqualTo("{\"afterSaleId\":\"6\",\"status\":\"PENDING_REVIEW\"}");
        assertThat(log.getToContent()).isEqualTo("{\"afterSaleId\":\"6\",\"status\":\"PENDING_RETURN\"}");
        assertThat(log.getRemark()).isEqualTo("上海市浦东新区张江路88号");
        assertThat(log.getCreatedAt()).isEqualTo(now);
        assertThat(log.getCreatedBy()).isEqualTo(1L);
    }

    @Test
    void missingShopOrOutOfScopeShopIsNotFound() {
        when(approvals.findShop(7)).thenReturn(null);
        assertThatThrownBy(() -> service.approve(7, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_NOT_FOUND);

        Order otherLocation = new Order();
        otherLocation.setId(4L);
        otherLocation.setLocationId(9L);
        otherLocation.setCustomerId(5L);
        when(approvals.findShop(8)).thenReturn(otherLocation);
        assertThatThrownBy(() -> service.approve(8, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_NOT_FOUND);

        verifyNoInteractions(reviews, sales, logs);
    }

    @Test
    void missingOrOutOfScopeLockedSaleIsNotFound() {
        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_NOT_FOUND);

        when(sales.selectForUpdate(6, 4, 3))
                .thenReturn(sale(AfterSaleType.RETURN_REFUND, AfterSaleStatus.PENDING_REVIEW, 9L));
        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_NOT_FOUND);

        verifyNoInteractions(logs);
    }

    @ParameterizedTest
    @EnumSource(value = AfterSaleStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "PENDING_REVIEW")
    void rejectsNonPendingReviewStatuses(AfterSaleStatus status) {
        when(sales.selectForUpdate(6, 4, 3)).thenReturn(sale(AfterSaleType.RETURN_REFUND, status, 3L));
        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_STATUS_CONFLICT);
        verifyNoInteractions(logs);
    }

    @Test
    void rejectsRefundOnlyType() {
        when(sales.selectForUpdate(6, 4, 3))
                .thenReturn(sale(AfterSaleType.REFUND_ONLY, AfterSaleStatus.PENDING_REVIEW, 3L));
        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_STATUS_CONFLICT);
        verifyNoInteractions(logs);
    }

    @Test
    void conditionalUpdateMissStopsBeforeSyncAndAudit() {
        AfterSale sale = sale(AfterSaleType.RETURN_REFUND, AfterSaleStatus.PENDING_REVIEW, 3L);
        when(sales.selectForUpdate(6, 4, 3)).thenReturn(sale);
        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_STATUS_CONFLICT);
        var sequence = inOrder(reviews, sales, approvals);
        sequence.verify(reviews).lockAndReview(4, 3, 5);
        sequence.verify(sales).selectForUpdate(6, 4, 3);
        sequence.verify(approvals).approve(sale, 1, LocalDateTime.now(clock));
        sequence.verifyNoMoreInteractions();
        verifyNoInteractions(logs);
    }

    @Test
    void auditInsertFailureAndDuplicateKeyThrowStatusConflict() {
        AfterSale sale = sale(AfterSaleType.RETURN_REFUND, AfterSaleStatus.PENDING_REVIEW, 3L);
        LocalDateTime now = LocalDateTime.now(clock);
        when(sales.selectForUpdate(6, 4, 3)).thenReturn(sale);
        when(approvals.approve(sale, 1, now)).thenReturn(1);
        when(ids.nextId()).thenReturn(99L);
        when(logs.insertShopLog(any(OrderOperateLog.class), eq(3L))).thenReturn(0);

        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_STATUS_CONFLICT);

        when(logs.insertShopLog(any(OrderOperateLog.class), eq(3L)))
                .thenThrow(new DuplicateKeyException("duplicate"));
        assertThatThrownBy(() -> service.approve(6, "退货地址"))
                .isInstanceOf(BizException.class).extracting("errorCode").isEqualTo(ORDER_STATUS_CONFLICT);
    }

    private AfterSale sale(AfterSaleType type, AfterSaleStatus status, long locationId) {
        AfterSale sale = new AfterSale();
        sale.setId(6L);
        sale.setShopOrderId(4L);
        sale.setLocationId(locationId);
        sale.setType(type);
        sale.setStatus(status);
        return sale;
    }
}
