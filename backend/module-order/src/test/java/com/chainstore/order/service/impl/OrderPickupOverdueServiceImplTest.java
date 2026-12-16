package com.chainstore.order.service.impl;

import static com.chainstore.order.api.dto.OrderStatus.PAID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderPickupOverdueServiceImplTest {

    // 2026-12-16 12:00:00 +08:00
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-16T04:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final OrderOperateLogMapper logMapper = mock(OrderOperateLogMapper.class);
    private final MerchantSettingApi settingApi = mock(MerchantSettingApi.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final AtomicLong seq = new AtomicLong(7000L);

    private final OrderPickupOverdueServiceImpl service = new OrderPickupOverdueServiceImpl(
            orderMapper, logMapper, settingApi, idGenerator, clock);

    @BeforeEach
    void setUp() {
        when(idGenerator.nextId()).thenAnswer(inv -> seq.incrementAndGet());
    }

    @Test
    void boundaryZeroDaysChecksSlotEndStrictlyAfter() {
        // pickup_date = 2026-12-16, slotEnd = 12:00:00 -> now == slotEnd 不超期
        Order exactEnd = pickupShop(1L, LocalDate.of(2026, 12, 16), LocalTime.of(12, 0), null);
        // slotEnd = 11:59:59 -> now 晚于 slotEnd，超期
        Order pastEnd = pickupShop(2L, LocalDate.of(2026, 12, 16), LocalTime.of(11, 59, 59), null);
        // 已标记则不重复处理
        Order alreadyMarked = pickupShop(3L, LocalDate.of(2026, 12, 15), LocalTime.of(10, 0),
                OrderTimerConvert.STATUS_EX_PICKUP_OVERDUE);

        assertThat(OrderPickupOverdueServiceImpl.isOverdue(exactEnd, now, 0)).isFalse();
        assertThat(OrderPickupOverdueServiceImpl.isOverdue(pastEnd, now, 0)).isTrue();
        assertThat(OrderPickupOverdueServiceImpl.isOverdue(alreadyMarked, now, 0)).isFalse();
    }

    @Test
    void boundaryPositiveDaysChecksLocalDateStrictlyAfterPickupDatePlusDays() {
        // now = 2026-12-16, pickupOverdueDays = 2
        // pickupDate = 2026-12-14 -> 14+2 = 16，当天不超期
        Order exactDay = pickupShop(1L, LocalDate.of(2026, 12, 14), LocalTime.of(10, 0), null);
        // pickupDate = 2026-12-13 -> 13+2 = 15 < 16，超期
        Order overdueDay = pickupShop(2L, LocalDate.of(2026, 12, 13), LocalTime.of(22, 0), null);

        assertThat(OrderPickupOverdueServiceImpl.isOverdue(exactDay, now, 2)).isFalse();
        assertThat(OrderPickupOverdueServiceImpl.isOverdue(overdueDay, now, 2)).isTrue();
    }

    @Test
    void markOverdueWritesLogOnlyWhenOptimisticLockSucceeds() {
        when(settingApi.currentReadOnly()).thenReturn(new MerchantSettings(
                15, 7, 1, 100, 50, 7, 0, 3, true, true, InventoryMode.PER_STORE, true));
        Order overdue1 = pickupShop(101L, LocalDate.of(2026, 12, 16), LocalTime.of(11, 0), null);
        Order overdue2 = pickupShop(102L, LocalDate.of(2026, 12, 15), LocalTime.of(18, 0), null);
        Order notYet = pickupShop(103L, LocalDate.of(2026, 12, 16), LocalTime.of(12, 0), null);

        when(orderMapper.selectShopOverduePickupCandidates(now.toLocalDate(), now.toLocalTime(), 100))
                .thenReturn(List.of(overdue1, overdue2, notYet));
        when(orderMapper.updateShopStatusEx(overdue1, PAID)).thenReturn(1);
        // overdue2 模拟乐观锁冲突（已被并发核销或已标记）
        when(orderMapper.updateShopStatusEx(overdue2, PAID)).thenReturn(0);
        when(logMapper.insertShopLog(any(), eq(10L))).thenReturn(1);

        int count = MerchantContext.callAs(1L, () -> service.markOverduePickupOrdersInCurrentMerchant(100));

        assertThat(count).isEqualTo(1);
        assertThat(overdue1.getStatusEx()).isEqualTo(OrderTimerConvert.STATUS_EX_PICKUP_OVERDUE);
        verify(logMapper, times(1)).insertShopLog(any(), eq(10L));
    }

    @Test
    void nonPositiveBatchSizeReturnsZeroImmediately() {
        assertThat(service.markOverduePickupOrdersInCurrentMerchant(0)).isZero();
        verify(orderMapper, never()).selectShopOverduePickupCandidates(any(), any(), eq(0));
    }

    private static Order pickupShop(long id, LocalDate pickupDate, LocalTime slotEnd, String statusEx) {
        Order order = new Order();
        order.setId(id);
        order.setLevel(OrderLevel.SHOP);
        order.setLocationId(10L);
        order.setFulfillmentType(OrderFulfillmentType.PICKUP.name());
        order.setStatus(PAID);
        order.setStatusEx(statusEx);
        order.setPickupDate(pickupDate);
        order.setPickupSlotEnd(slotEnd);
        order.setVersion(0);
        return order;
    }
}
