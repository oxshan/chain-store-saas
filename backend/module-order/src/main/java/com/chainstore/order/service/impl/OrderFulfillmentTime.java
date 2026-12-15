package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

record OrderFulfillmentTime(LocalDateTime earliestPickupTime, LocalDate expectedShipDate) {

    static OrderFulfillmentTime calculate(LocalDateTime now, List<Integer> presaleLeadMinutes) {
        if (presaleLeadMinutes.isEmpty()) {
            throw new IllegalArgumentException("计算履约时间至少需要一个商品行");
        }
        int maxLeadMinutes = 0;
        for (int minutes : presaleLeadMinutes) {
            if (minutes < 0) {
                throw new IllegalArgumentException("提前预订时长不能为负");
            }
            maxLeadMinutes = Math.max(maxLeadMinutes, minutes);
        }
        LocalDateTime readyAt = now.plusMinutes(maxLeadMinutes);
        return new OrderFulfillmentTime(readyAt, maxLeadMinutes == 0 ? null : readyAt.toLocalDate());
    }

    void validatePickupSlot(LocalDate pickupDate, LocalTime pickupSlotStart, LocalTime pickupSlotEnd) {
        if (pickupDate == null || pickupSlotStart == null || pickupSlotEnd == null
                || !pickupSlotEnd.isAfter(pickupSlotStart)) {
            throw new BizException(OrderErrorCode.PICKUP_SLOT_REQUIRED);
        }
        if (pickupDate.atTime(pickupSlotStart).isBefore(earliestPickupTime)) {
            throw new BizException(OrderErrorCode.PICKUP_TOO_EARLY);
        }
    }
}
