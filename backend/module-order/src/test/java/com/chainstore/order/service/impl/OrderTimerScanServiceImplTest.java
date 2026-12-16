package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.config.OrderTimerProperties;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAutoCompleteService;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.order.service.OrderPickupOverdueService;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderTimerScanServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-17T02:00:00Z"), ZONE);
    private static final LocalDateTime NOW = LocalDateTime.now(FIXED_CLOCK);
    private static final LocalDate TODAY = LocalDate.now(FIXED_CLOCK);

    private OrderMapper orderMapper;
    private OrderUnpaidTimeoutService unpaidTimeoutService;
    private OrderAutoConfirmService autoConfirmService;
    private OrderAutoCompleteService autoCompleteService;
    private OrderPickupOverdueService pickupOverdueService;
    private OrderTimerScanServiceImpl scanService;

    @BeforeEach
    void setUp() {
        orderMapper = mock(OrderMapper.class);
        unpaidTimeoutService = mock(OrderUnpaidTimeoutService.class);
        autoConfirmService = mock(OrderAutoConfirmService.class);
        autoCompleteService = mock(OrderAutoCompleteService.class);
        pickupOverdueService = mock(OrderPickupOverdueService.class);
        OrderTimerProperties properties = new OrderTimerProperties(true, 50, 60000L);
        scanService = new OrderTimerScanServiceImpl(
                orderMapper,
                unpaidTimeoutService,
                autoConfirmService,
                autoCompleteService,
                pickupOverdueService,
                properties,
                FIXED_CLOCK);
    }

    @Test
    void scanUnpaidTimeoutIsolatesPerOrderFailureAndCountsCanceled() {
        Order o1 = order(101L, 1001L);
        Order o2 = order(102L, 1002L);
        Order o3 = order(103L, 1003L);
        when(orderMapper.selectPayExpiredUnpaidAcrossMerchants(NOW, 50))
                .thenReturn(List.of(o1, o2, o3));
        when(unpaidTimeoutService.handleUnpaidTimeout(101L, 1001L))
                .thenThrow(new IllegalStateException("transient"));
        when(unpaidTimeoutService.handleUnpaidTimeout(102L, 1002L))
                .thenReturn(TimeoutCancelOutcome.ALREADY_TERMINAL);
        when(unpaidTimeoutService.handleUnpaidTimeout(103L, 1003L))
                .thenReturn(TimeoutCancelOutcome.CANCELED);

        int count = scanService.scanUnpaidTimeoutOrders();

        assertThat(count).isEqualTo(1);
        verify(unpaidTimeoutService).handleUnpaidTimeout(101L, 1001L);
        verify(unpaidTimeoutService).handleUnpaidTimeout(102L, 1002L);
        verify(unpaidTimeoutService).handleUnpaidTimeout(103L, 1003L);
    }

    @Test
    void scanAutoConfirmSwitchesMerchantContextAndIsolatesFailure() {
        Order o1 = order(201L, 2001L);
        Order o2 = order(202L, 2002L);
        when(orderMapper.selectShopExpiredShippedAcrossMerchants(NOW, 50))
                .thenReturn(List.of(o1, o2));

        List<Long> seenMerchants = new ArrayList<>();
        when(autoConfirmService.autoConfirmIfExpired(2001L)).thenAnswer(inv -> {
            seenMerchants.add(MerchantContext.get());
            throw new IllegalStateException("broken item");
        });
        when(autoConfirmService.autoConfirmIfExpired(2002L)).thenAnswer(inv -> {
            seenMerchants.add(MerchantContext.get());
            return true;
        });

        int count = scanService.scanAutoConfirmOrders();

        assertThat(count).isEqualTo(1);
        assertThat(seenMerchants).containsExactly(201L, 202L);
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void scanAutoCompleteSwitchesMerchantContextAndIsolatesFailure() {
        Order o1 = order(301L, 3001L);
        Order o2 = order(302L, 3002L);
        when(orderMapper.selectShopExpiredReceivedAcrossMerchants(NOW, 50))
                .thenReturn(List.of(o1, o2));

        List<Long> seenMerchants = new ArrayList<>();
        when(autoCompleteService.autoCompleteIfExpired(3001L)).thenAnswer(inv -> {
            seenMerchants.add(MerchantContext.get());
            throw new IllegalStateException("db err");
        });
        when(autoCompleteService.autoCompleteIfExpired(3002L)).thenAnswer(inv -> {
            seenMerchants.add(MerchantContext.get());
            return true;
        });

        int count = scanService.scanAutoCompleteOrders();

        assertThat(count).isEqualTo(1);
        assertThat(seenMerchants).containsExactly(301L, 302L);
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void scanPickupOverdueSwitchesMerchantContextAndIsolatesFailure() {
        when(orderMapper.selectShopPickupOverdueCandidateMerchantIdsAcrossMerchants(TODAY, 50))
                .thenReturn(List.of(401L, 402L));

        List<Long> seenMerchants = new ArrayList<>();
        when(pickupOverdueService.markOverduePickupOrdersInCurrentMerchant(50)).thenAnswer(inv -> {
            Long current = MerchantContext.get();
            seenMerchants.add(current);
            if (Long.valueOf(401L).equals(current)) {
                throw new IllegalStateException("merchant setting unavailable");
            }
            return 2;
        });

        int count = scanService.scanPickupOverdueOrders();

        assertThat(count).isEqualTo(2);
        assertThat(seenMerchants).containsExactly(401L, 402L);
        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void runAllScansContinuesWhenOneScanThrows() {
        when(orderMapper.selectPayExpiredUnpaidAcrossMerchants(NOW, 50))
                .thenThrow(new IllegalStateException("unpaid query err"));
        when(orderMapper.selectShopExpiredShippedAcrossMerchants(NOW, 50)).thenReturn(List.of());
        when(orderMapper.selectShopExpiredReceivedAcrossMerchants(NOW, 50)).thenReturn(List.of());
        when(orderMapper.selectShopPickupOverdueCandidateMerchantIdsAcrossMerchants(TODAY, 50)).thenReturn(List.of());

        scanService.runAllScans();

        verify(orderMapper).selectShopExpiredShippedAcrossMerchants(NOW, 50);
        verify(orderMapper).selectShopExpiredReceivedAcrossMerchants(NOW, 50);
        verify(orderMapper).selectShopPickupOverdueCandidateMerchantIdsAcrossMerchants(TODAY, 50);
    }

    private static Order order(long merchantId, long id) {
        Order order = new Order();
        order.setMerchantId(merchantId);
        order.setId(id);
        return order;
    }
}
