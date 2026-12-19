package com.chainstore.fulfillment.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import com.chainstore.fulfillment.api.PickupCodeStatus;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.PickupRecordQueryDTO;
import com.chainstore.fulfillment.mapper.PickupCodeMapper;
import com.chainstore.fulfillment.model.PickupCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class PickupCodeApiImplTest {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), SHANGHAI);

    private PickupCodeMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = mock(PickupCodeMapper.class);
    }

    @Test
    void createForOrderReturnsExistingWithoutInsert() {
        PickupCode existing = entity(1L, 100L, 200L, "123456789012", PickupCodeStatus.UNUSED);
        when(mapper.selectByShopOrderId(100L)).thenReturn(existing);

        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK);
        PickupCodeDTO dto = api.createForOrder(100L, 200L);

        assertThat(dto.getId()).isEqualTo(1L);
        assertThat(dto.getCode()).isEqualTo("123456789012");
        assertThat(dto.getStatus()).isEqualTo(PickupCodeStatus.UNUSED);
        verify(mapper, never()).insert(any(PickupCode.class));
    }

    @Test
    void createForOrderRetriesOnCodeCollisionAndSucceeds() {
        List<String> codes = List.of("111111111111", "222222222222", "333333333333");
        AtomicInteger idx = new AtomicInteger();
        when(mapper.selectByShopOrderId(101L)).thenReturn(null);
        when(mapper.insert(any(PickupCode.class))).thenAnswer(inv -> {
            PickupCode e = inv.getArgument(0);
            if (!"333333333333".equals(e.getCode())) {
                throw new DuplicateKeyException("Duplicate entry for uk_ful_pickup_code_merchant_code");
            }
            e.setId(99L);
            return 1;
        });

        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK, () -> codes.get(idx.getAndIncrement()));
        PickupCodeDTO dto = api.createForOrder(101L, 201L);

        assertThat(dto.getId()).isEqualTo(99L);
        assertThat(dto.getCode()).isEqualTo("333333333333");
        assertThat(dto.getStatus()).isEqualTo(PickupCodeStatus.UNUSED);
        verify(mapper, times(3)).insert(any(PickupCode.class));
    }

    @Test
    void createForOrderReturnsConcurrentRecordWhenShopOrderAlreadyCreated() {
        PickupCode concurrent = entity(88L, 102L, 202L, "999999999999", PickupCodeStatus.UNUSED);
        when(mapper.selectByShopOrderId(102L)).thenReturn(null);
        when(mapper.selectByShopOrderIdForUpdate(102L)).thenReturn(concurrent);
        when(mapper.insert(any(PickupCode.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for uk_ful_pickup_code_shop_order"));

        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK, () -> "000000000001");
        PickupCodeDTO dto = api.createForOrder(102L, 202L);

        assertThat(dto.getId()).isEqualTo(88L);
        assertThat(dto.getCode()).isEqualTo("999999999999");
        verify(mapper, times(1)).insert(any(PickupCode.class));
        verify(mapper, times(1)).selectByShopOrderIdForUpdate(102L);
    }

    @Test
    void createForOrderThrowsAfterExhaustingRetries() {
        when(mapper.selectByShopOrderId(103L)).thenReturn(null);
        when(mapper.insert(any(PickupCode.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for uk_ful_pickup_code_merchant_code"));

        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK, () -> "111111111111");
        assertThatThrownBy(() -> api.createForOrder(103L, 203L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("重试次数");
    }

    @Test
    void verifyRejectsBlankMissingWrongLocationUsedAndVoid() {
        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK);

        assertThatThrownBy(() -> api.verify("   ", 200L, 10L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND);

        when(mapper.selectByCode("123456789012")).thenReturn(null);
        assertThatThrownBy(() -> api.verify("123456789012", 200L, 10L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_CODE_NOT_FOUND);

        PickupCode otherStore = entity(2L, 100L, 201L, "123456789012", PickupCodeStatus.UNUSED);
        when(mapper.selectByCode("123456789012")).thenReturn(otherStore);
        assertThatThrownBy(() -> api.verify("123456789012", 200L, 10L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_LOCATION_MISMATCH);

        PickupCode used = entity(3L, 100L, 200L, "123456789012", PickupCodeStatus.USED);
        when(mapper.selectByCode("123456789012")).thenReturn(used);
        assertThatThrownBy(() -> api.verify("123456789012", 200L, 10L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_CODE_ALREADY_USED);

        PickupCode voided = entity(4L, 100L, 200L, "123456789012", PickupCodeStatus.VOID);
        when(mapper.selectByCode("123456789012")).thenReturn(voided);
        assertThatThrownBy(() -> api.verify("123456789012", 200L, 10L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_CODE_VOID);
    }

    @Test
    void verifyOnCasMissReadsLatestStatusForUpdate() {
        PickupCode unused = entity(5L, 100L, 200L, "555555555555", PickupCodeStatus.UNUSED);
        PickupCode nowVoid = entity(5L, 100L, 200L, "555555555555", PickupCodeStatus.VOID);
        LocalDateTime now = LocalDateTime.now(FIXED_CLOCK);

        when(mapper.selectByCode("555555555555")).thenReturn(unused);
        when(mapper.casVerify(eq(5L), eq(10L), eq(now), eq(now), eq(10L))).thenReturn(0);
        when(mapper.selectByIdForUpdate(5L)).thenReturn(nowVoid);

        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK);
        assertThatThrownBy(() -> api.verify("555555555555", 200L, 10L))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(FulfillmentErrorCode.PICKUP_CODE_VOID);
    }

    @Test
    void listVerifiedRecordsShortCircuitsEmptyLocationIds() {
        PickupCodeApiImpl api = new PickupCodeApiImpl(mapper, FIXED_CLOCK);
        PageResult<PickupCodeDTO> result = api.listVerifiedRecords(PickupRecordQueryDTO.builder()
                .locationIds(List.of())
                .pageNo(1)
                .pageSize(10)
                .build());

        assertThat(result.list()).isEmpty();
        assertThat(result.total()).isZero();
        verify(mapper, never()).selectVerifiedPage(any(), any(), any(), any());
    }

    private static PickupCode entity(long id, long shopOrderId, long locationId, String code, PickupCodeStatus status) {
        PickupCode e = new PickupCode();
        e.setId(id);
        e.setShopOrderId(shopOrderId);
        e.setLocationId(locationId);
        e.setCode(code);
        e.setStatus(status.name());
        e.setVersion(0);
        return e;
    }
}
