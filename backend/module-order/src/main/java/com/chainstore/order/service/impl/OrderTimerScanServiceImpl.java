package com.chainstore.order.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.config.OrderTimerProperties;
import com.chainstore.order.enums.TimeoutCancelOutcome;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAutoCompleteService;
import com.chainstore.order.service.OrderAutoConfirmService;
import com.chainstore.order.service.OrderPickupOverdueService;
import com.chainstore.order.service.OrderTimerScanService;
import com.chainstore.order.service.OrderUnpaidTimeoutService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 跨商户订单定时兜底扫描服务实现。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderTimerScanServiceImpl implements OrderTimerScanService {

    private final OrderMapper orderMapper;
    private final OrderUnpaidTimeoutService orderUnpaidTimeoutService;
    private final OrderAutoConfirmService orderAutoConfirmService;
    private final OrderAutoCompleteService orderAutoCompleteService;
    private final OrderPickupOverdueService orderPickupOverdueService;
    private final OrderTimerProperties properties;
    private final Clock clock;

    @Override
    public int scanUnpaidTimeoutOrders() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Order> candidates = orderMapper.selectPayExpiredUnpaidAcrossMerchants(now, properties.batchSize());
        int processed = 0;
        for (Order pay : candidates) {
            if (pay == null || pay.getMerchantId() == null || pay.getId() == null) {
                continue;
            }
            try {
                TimeoutCancelOutcome outcome = orderUnpaidTimeoutService.handleUnpaidTimeout(
                        pay.getMerchantId(), pay.getId());
                if (outcome == TimeoutCancelOutcome.CANCELED) {
                    processed++;
                }
            } catch (RuntimeException e) {
                log.warn("order.timer.unpaid_timeout_failed merchantId={} payOrderId={} err={}",
                        pay.getMerchantId(), pay.getId(), e.getMessage(), e);
            }
        }
        return processed;
    }

    @Override
    public int scanAutoConfirmOrders() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Order> candidates = orderMapper.selectShopExpiredShippedAcrossMerchants(now, properties.batchSize());
        int processed = 0;
        for (Order shop : candidates) {
            if (shop == null || shop.getMerchantId() == null || shop.getId() == null) {
                continue;
            }
            try {
                boolean confirmed = MerchantContext.callAs(
                        shop.getMerchantId(),
                        () -> orderAutoConfirmService.autoConfirmIfExpired(shop.getId()));
                if (confirmed) {
                    processed++;
                }
            } catch (RuntimeException e) {
                log.warn("order.timer.auto_confirm_failed merchantId={} shopOrderId={} err={}",
                        shop.getMerchantId(), shop.getId(), e.getMessage(), e);
            }
        }
        return processed;
    }

    @Override
    public int scanAutoCompleteOrders() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Order> candidates = orderMapper.selectShopExpiredReceivedAcrossMerchants(now, properties.batchSize());
        int processed = 0;
        for (Order shop : candidates) {
            if (shop == null || shop.getMerchantId() == null || shop.getId() == null) {
                continue;
            }
            try {
                boolean completed = MerchantContext.callAs(
                        shop.getMerchantId(),
                        () -> orderAutoCompleteService.autoCompleteIfExpired(shop.getId()));
                if (completed) {
                    processed++;
                }
            } catch (RuntimeException e) {
                log.warn("order.timer.auto_complete_failed merchantId={} shopOrderId={} err={}",
                        shop.getMerchantId(), shop.getId(), e.getMessage(), e);
            }
        }
        return processed;
    }

    @Override
    public int scanPickupOverdueOrders() {
        LocalDate today = LocalDate.now(clock);
        int batchSize = properties.batchSize();
        List<Long> merchantIds = orderMapper.selectShopPickupOverdueCandidateMerchantIdsAcrossMerchants(today, batchSize);
        int totalMarked = 0;
        for (Long merchantId : merchantIds) {
            if (merchantId == null) {
                continue;
            }
            try {
                int marked = MerchantContext.callAs(
                        merchantId,
                        () -> orderPickupOverdueService.markOverduePickupOrdersInCurrentMerchant(batchSize));
                totalMarked += marked;
            } catch (RuntimeException e) {
                log.warn("order.timer.pickup_overdue_failed merchantId={} err={}",
                        merchantId, e.getMessage(), e);
            }
        }
        return totalMarked;
    }

    @Override
    public void runAllScans() {
        runSafely("unpaid_timeout", this::scanUnpaidTimeoutOrders);
        runSafely("auto_confirm", this::scanAutoConfirmOrders);
        runSafely("auto_complete", this::scanAutoCompleteOrders);
        runSafely("pickup_overdue", this::scanPickupOverdueOrders);
    }

    private void runSafely(String taskName, Runnable scan) {
        try {
            scan.run();
        } catch (RuntimeException e) {
            log.error("order.timer.scan_error task={} err={}", taskName, e.getMessage(), e);
        }
    }
}
