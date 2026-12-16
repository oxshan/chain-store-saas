package com.chainstore.order.service.impl;

import static com.chainstore.order.api.dto.OrderStatus.PAID;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.convert.OrderTimerConvert;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.OrderPickupOverdueService;
import com.chainstore.platform.api.MerchantSettingApi;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 自提单超期未取标记服务实现。
 *
 * <p>超期边界定义：
 * <ul>
 *   <li>当 {@code pickupOverdueDays <= 0} 时：要求 {@code pickupDate != null && pickupSlotEnd != null}，
 *       且当前时间严格晚于 {@code LocalDateTime.of(pickupDate, pickupSlotEnd)}。</li>
 *   <li>当 {@code pickupOverdueDays > 0} 时：要求 {@code pickupDate != null}，
 *       且当前日期严格晚于 {@code pickupDate.plusDays(pickupOverdueDays)}。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class OrderPickupOverdueServiceImpl implements OrderPickupOverdueService {

    private final OrderMapper orderMapper;
    private final OrderOperateLogMapper orderOperateLogMapper;
    private final MerchantSettingApi merchantSettingApi;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int markOverduePickupOrdersInCurrentMerchant(int batchSize) {
        if (batchSize <= 0) {
            return 0;
        }
        MerchantContext.require();
        int pickupOverdueDays = Math.max(0, merchantSettingApi.currentReadOnly().pickupOverdueDays());
        LocalDateTime now = LocalDateTime.now(clock);

        LocalDate cutoffDate = pickupOverdueDays == 0
                ? now.toLocalDate()
                : now.toLocalDate().minusDays(pickupOverdueDays);
        LocalTime nowTime = pickupOverdueDays == 0 ? now.toLocalTime() : null;

        List<Order> candidates = orderMapper.selectShopOverduePickupCandidates(cutoffDate, nowTime, batchSize);
        int marked = 0;
        for (Order shop : candidates) {
            if (!isOverdue(shop, now, pickupOverdueDays)) {
                continue;
            }
            OrderOperateLog log = OrderTimerConvert.markPickupOverdue(shop, idGenerator.nextId(), now);
            if (orderMapper.updateShopStatusEx(shop, PAID) == 1) {
                orderOperateLogMapper.insertShopLog(log, shop.getLocationId());
                marked++;
            }
        }
        return marked;
    }

    static boolean isOverdue(Order shop, LocalDateTime now, int pickupOverdueDays) {
        if (shop == null
                || now == null
                || !OrderFulfillmentType.PICKUP.name().equals(shop.getFulfillmentType())
                || shop.getStatus() != PAID
                || OrderTimerConvert.STATUS_EX_PICKUP_OVERDUE.equals(shop.getStatusEx())
                || shop.getPickupDate() == null) {
            return false;
        }
        if (pickupOverdueDays <= 0) {
            if (shop.getPickupSlotEnd() == null) {
                return false;
            }
            return now.isAfter(LocalDateTime.of(shop.getPickupDate(), shop.getPickupSlotEnd()));
        }
        return now.toLocalDate().isAfter(shop.getPickupDate().plusDays(pickupOverdueDays));
    }
}
