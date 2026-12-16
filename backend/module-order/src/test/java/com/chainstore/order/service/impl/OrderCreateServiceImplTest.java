package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.api.OrderPayApi;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.CheckoutBO;
import com.chainstore.order.bo.OrderCreationBO;
import com.chainstore.order.bo.OrderQuoteBO;
import com.chainstore.order.bo.OrderReservationBO;
import com.chainstore.order.dto.OrderCreateReqDTO;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.service.CartCheckoutService;
import com.chainstore.order.service.OrderCheckoutService;
import com.chainstore.order.service.OrderCreationWriterService;
import com.chainstore.order.service.OrderOutboxService;
import com.chainstore.order.service.OrderReservationService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.dto.PickupSlot;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OrderCreateServiceImplTest {

    private final Clock clock = mock(Clock.class);
    private final MerchantApi merchants = mock(MerchantApi.class);
    private final MerchantSettingApi settings = mock(MerchantSettingApi.class);
    private final MemberApi members = mock(MemberApi.class);
    private final OrderCheckoutService checkout = mock(OrderCheckoutService.class);
    private final PickupSlotApi slots = mock(PickupSlotApi.class);
    private final SnowflakeIdGenerator ids = mock(SnowflakeIdGenerator.class);
    private final OrderNoGenerator numbers = mock(OrderNoGenerator.class);
    private final OrderReservationService reservations = mock(OrderReservationService.class);
    private final OrderCreationWriterService writer = mock(OrderCreationWriterService.class);
    private final CartCheckoutService carts = mock(CartCheckoutService.class);
    private final OrderPayApi payments = mock(OrderPayApi.class);
    private final OrderOutboxService outbox = mock(OrderOutboxService.class);
    private final OrderCreateServiceImpl service = new OrderCreateServiceImpl(merchants, settings, members,
            mock(CustomerApi.class), checkout, slots, ids, numbers, reservations, writer, carts, payments, outbox, clock);
    private final LocalDateTime now = LocalDateTime.parse("2026-12-31T23:30:00.123");
    private final LocalDateTime earliest = now.plusMinutes(30).withNano(0);
    private final OrderCreateReqDTO request = new OrderCreateReqDTO();

    @BeforeEach
    void prepare() {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-31T15:30:00.123456Z"));
        var merchant = mock(MerchantInfo.class);
        when(merchant.id()).thenReturn(11L);
        when(merchants.requireOpenShop("cake")).thenReturn(merchant);
        when(members.ensureMember(22)).thenAnswer(call -> {
            assertThat(MerchantContext.require()).isEqualTo(11L);
            return 33L;
        });
        request.setFulfillmentType(OrderFulfillmentType.PICKUP);
        request.setStoreId(44L);
        request.setPickupDate(earliest.toLocalDate());
        request.setPickupSlotStart(earliest.toLocalTime());
        request.setPickupSlotEnd(earliest.plusHours(1).toLocalTime());
    }

    @Test
    void exactEarliestSlotUsesSingleShanghaiInstantAndSameQuoteAndIdentifiersThroughPayment() {
        var rules = mock(MerchantSettings.class);
        when(settings.currentReadOnly()).thenReturn(rules);
        when(rules.unpaidCancelMinutes()).thenReturn(37);
        when(ids.nextId()).thenReturn(55L, 66L);
        when(numbers.next()).thenReturn("202612312330000001", "202612312330000002");
        var amounts = new PricingAmounts(1, 100L, 0L, 100L, 0, 0L, 0L, 0L);
        var quote = new OrderQuoteBO(List.of(amounts), amounts, List.of(), null, "{}");
        var result = CheckoutBO.builder().earliestPickupTime(earliest).items(List.of()).quote(quote).build();
        when(checkout.prepare(eq(22L), any(), eq(now))).thenReturn(result);
        var slot = new PickupSlot(request.getPickupDate(), request.getPickupSlotStart(), request.getPickupSlotEnd(), 2, 1);
        when(slots.listAvailable(44, earliest, 1)).thenReturn(List.of(slot));

        var response = service.create("cake", 22, request);

        var reservation = ArgumentCaptor.forClass(OrderReservationBO.class);
        var creation = ArgumentCaptor.forClass(OrderCreationBO.class);
        var calls = inOrder(reservations, writer, carts, payments);
        calls.verify(reservations).reserve(reservation.capture());
        calls.verify(writer).write(creation.capture());
        calls.verify(carts).consume(22, result.getItems());
        calls.verify(payments).markPaid(55, now, null);
        verifyNoInteractions(outbox);
        verify(clock).instant();
        assertThat(reservation.getValue().getPickupSlot()).isSameAs(slot);
        assertThat(reservation.getValue().getCheckout()).isSameAs(result);
        assertThat(reservation.getValue().getMemberId()).isEqualTo(33);
        assertThat(reservation.getValue().getShopOrderId()).isEqualTo(66);
        assertThat(reservation.getValue().getShopOrderNo()).isEqualTo(response.getShopOrderNo());
        assertThat(creation.getValue().getShopOrderId()).isEqualTo(66);
        assertThat(creation.getValue().getCheckout()).isSameAs(result);
        assertThat(creation.getValue().getCreatedAt()).isEqualTo(now);
        assertThat(creation.getValue().getExpiredAt()).isEqualTo(now.plusMinutes(37));
        assertThat(response.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(response.getExpiredAt()).isNull();
    }

    @Test
    void rejectsSameHoursOnAnotherDayBeforeAllocatingNumbers() {
        when(checkout.prepare(eq(22L), any(), eq(now)))
                .thenReturn(CheckoutBO.builder().earliestPickupTime(earliest).build());
        var wrongDate = new PickupSlot(request.getPickupDate().plusDays(1), request.getPickupSlotStart(),
                request.getPickupSlotEnd(), 2, 1);
        when(slots.listAvailable(44, earliest, 1)).thenReturn(List.of(wrongDate));
        assertThatThrownBy(() -> service.create("cake", 22, request)).isInstanceOfSatisfying(BizException.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(OrderErrorCode.PICKUP_SLOT_UNAVAILABLE));
        verifyNoInteractions(ids, numbers, reservations, writer, carts, payments, outbox);
    }
}
