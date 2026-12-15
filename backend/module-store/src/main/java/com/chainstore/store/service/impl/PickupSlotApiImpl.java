package com.chainstore.store.service.impl;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.PickupSlot;
import com.chainstore.store.enums.ReservationStatus;
import com.chainstore.store.mapper.LocationMapper;
import com.chainstore.store.mapper.PickupBlackoutMapper;
import com.chainstore.store.mapper.PickupSlotBookingMapper;
import com.chainstore.store.mapper.PickupSlotReservationMapper;
import com.chainstore.store.mapper.PickupSlotRuleMapper;
import com.chainstore.store.model.Location;
import com.chainstore.store.model.PickupBlackout;
import com.chainstore.store.model.PickupSlotBooking;
import com.chainstore.store.model.PickupSlotReservation;
import com.chainstore.store.model.PickupSlotRule;
import com.chainstore.store.service.impl.PickupSlotCalculator.SlotKey;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** {@link PickupSlotApi} 的实现：自提时段展开、幂等占用与释放。 */
@Service
public class PickupSlotApiImpl implements PickupSlotApi {

    private static final int MIN_DAYS = 1;
    private static final int MAX_DAYS = 30;

    private final LocationMapper locations;
    private final PickupSlotRuleMapper rules;
    private final PickupBlackoutMapper blackouts;
    private final PickupSlotBookingMapper bookings;
    private final PickupSlotReservationMapper reservations;
    private final Clock clock;

    public PickupSlotApiImpl(
            LocationMapper locations,
            PickupSlotRuleMapper rules,
            PickupBlackoutMapper blackouts,
            PickupSlotBookingMapper bookings,
            PickupSlotReservationMapper reservations,
            Clock clock) {
        this.locations = locations;
        this.rules = rules;
        this.blackouts = blackouts;
        this.bookings = bookings;
        this.reservations = reservations;
        this.clock = clock;
    }

    @Override
    public List<PickupSlot> listAvailable(long locationId, LocalDateTime earliest, int days) {
        if (earliest == null || days < MIN_DAYS || days > MAX_DAYS) {
            throw new BizException(CommonErrorCode.PARAM_INVALID);
        }
        Location location = locations.selectById(locationId);
        if (location == null) {
            throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
        }
        if (!isPickupOpen(location)) {
            return List.of();
        }
        List<PickupSlotRule> storeRules = rules.selectByLocationId(locationId);
        if (storeRules.isEmpty()) {
            return List.of();
        }
        LocalDate startDate = earliest.toLocalDate();
        LocalDate endDate = startDate.plusDays(days - 1L);

        Set<LocalDate> blackoutDates = blackouts.selectByLocationAndDateRange(locationId, startDate, endDate).stream()
                .map(PickupBlackout::getBlackoutDate)
                .collect(Collectors.toSet());

        Map<SlotKey, PickupSlotBooking> bookingMap = bookings.selectByLocationAndDateRange(locationId, startDate, endDate)
                .stream()
                .collect(Collectors.toMap(
                        b -> new SlotKey(b.getSlotDate(), b.getSlotStart()),
                        Function.identity(),
                        (a, b) -> a));

        return PickupSlotCalculator.expand(storeRules, blackoutDates, bookingMap, earliest, days);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(long locationId, LocalDate date, LocalTime slotStart, String bizNo) {
        if (date == null || slotStart == null || bizNo == null || bizNo.isBlank() || bizNo.length() > 64) {
            throw new BizException(CommonErrorCode.PARAM_INVALID);
        }
        // 1. 幂等检查
        PickupSlotReservation existing = reservations.selectByBizNo(bizNo);
        if (existing != null) {
            if (ReservationStatus.RESERVED.name().equals(existing.getStatus())) {
                return;
            }
            throw new BizException(StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
        }

        // 2. 校验门店支持自提且营业中
        Location location = locations.selectById(locationId);
        if (location == null) {
            throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
        }
        if (!isPickupOpen(location)) {
            throw new BizException(StoreErrorCode.PICKUP_NOT_ENABLED);
        }

        // 3. 校验时段未过期、非不可预约日、且命中时段规则
        LocalDateTime now = LocalDateTime.now(clock);
        if (LocalDateTime.of(date, slotStart).isBefore(now)) {
            throw new BizException(StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
        }
        if (blackouts.selectByLocationAndDate(locationId, date) != null) {
            throw new BizException(StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
        }
        OptionalInt ruleCapacity = PickupSlotCalculator.matchRuleCapacity(rules.selectByLocationId(locationId), date, slotStart);
        if (ruleCapacity.isEmpty()) {
            throw new BizException(StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
        }

        // 4. 写入预约记录（UK(merchant_id, biz_no) 保证并发下同 bizNo 幂等）
        PickupSlotReservation reservation = new PickupSlotReservation();
        reservation.setLocationId(locationId);
        reservation.setSlotDate(date);
        reservation.setSlotStart(slotStart);
        reservation.setBizNo(bizNo);
        reservation.setStatus(ReservationStatus.RESERVED.name());
        try {
            reservations.insert(reservation);
        } catch (DuplicateKeyException e) {
            PickupSlotReservation concurrent = reservations.selectByBizNo(bizNo);
            if (concurrent != null && ReservationStatus.RESERVED.name().equals(concurrent.getStatus())) {
                return;
            }
            throw new BizException(StoreErrorCode.PICKUP_SLOT_UNAVAILABLE);
        }

        // 5. 原子占用名额（首次预约按需生成 booking 行，容量取规则快照；并发由唯一索引 + 条件更新保证不超约）
        claimCapacity(locationId, date, slotStart, ruleCapacity.getAsInt(), now);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(String bizNo) {
        if (bizNo == null || bizNo.isBlank()) {
            return;
        }
        PickupSlotReservation existing = reservations.selectByBizNo(bizNo);
        if (existing == null || !ReservationStatus.RESERVED.name().equals(existing.getStatus())) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int updated = reservations.markReleasedIfReserved(existing.getId(), now);
        if (updated == 1) {
            bookings.decrementBookedIfPositive(existing.getLocationId(), existing.getSlotDate(), existing.getSlotStart(), now);
        }
    }

    private void claimCapacity(long locationId, LocalDate date, LocalTime slotStart, int capacitySnapshot, LocalDateTime now) {
        if (bookings.selectBySlot(locationId, date, slotStart) == null) {
            bookings.upsertInitial(IdWorker.getId(), locationId, date, slotStart, capacitySnapshot, now);
        }
        if (bookings.incrementBookedIfAvailable(locationId, date, slotStart, now) != 1) {
            throw new BizException(StoreErrorCode.PICKUP_SLOT_FULL);
        }
    }

    private static boolean isPickupOpen(Location location) {
        return LocationType.STORE.name().equals(location.getType())
                && LocationStatus.ACTIVE.name().equals(location.getStatus())
                && Boolean.TRUE.equals(location.getPickupEnabled());
    }
}
