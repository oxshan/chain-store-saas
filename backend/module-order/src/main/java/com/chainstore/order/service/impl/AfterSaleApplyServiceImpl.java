package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.bo.RefundQuoteBO;
import com.chainstore.order.bo.RefundQuoteLineBO;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.enums.OrderLevel;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.AfterSaleItem;
import com.chainstore.order.model.Order;
import com.chainstore.order.model.OrderOperateLog;
import com.chainstore.order.service.AfterSaleApplyService;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundQuoteService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@RequiredArgsConstructor
public class AfterSaleApplyServiceImpl implements AfterSaleApplyService {

    private final RefundQuoteService quotes;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final AfterSaleItemMapper lines;
    private final OrderOperateLogMapper logs;
    private final OrderAfterSaleService reviews;
    private final SnowflakeIdGenerator ids;
    private final OrderNoGenerator numbers;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public AfterSaleApplicationBO apply(long shopId, long customerId, AfterSaleType type,
                                        List<AfterSaleSelectionBO> items, String reason, String description) {
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || reason == null || reason.isBlank() || reason.length() > 64
                || description != null && description.length() > 500) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        // quote 在当前事务校验实际隔离级别、归属和履约数量，并持有 SHOP、ITEM、PAY 锁。
        var quote = quotes.quote(shopId, customerId, type, items);
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        var start = AfterSaleTransition.start(type);
        AfterSale sale = application(shop, type, start, quote, reason, description);
        try {
            requireOne(sales.insertForShop(sale, customerId));
            for (var share : quote.getItems()) {
                requireOne(lines.insertForShop(line(sale, share), shopId, shop.getLocationId()));
            }
            requireOne(logs.insertShopLog(log(sale), shop.getLocationId()));
        } catch (DuplicateKeyException duplicate) {
            throw BizException.withCause(ORDER_STATUS_CONFLICT, duplicate);
        }
        reviews.synchronize(shopId, shop.getLocationId(), customerId);
        return new AfterSaleApplicationBO(sale.getId(), sale.getAfterSaleNo(), shop.getPayOrderId(),
                sale.getStatus(), sale.getRefundAmount(), sale.getRefundPoints(), start.initiateRefund());
    }

    private AfterSale application(Order shop, AfterSaleType type, AfterSaleTransition start,
                                  RefundQuoteBO quote, String reason, String description) {
        var sale = new AfterSale();
        sale.setId(ids.nextId());
        sale.setAfterSaleNo(numbers.next());
        sale.setShopOrderId(shop.getId());
        sale.setLocationId(shop.getLocationId());
        sale.setType(type);
        sale.setStatus(start.status());
        sale.setReason(reason);
        sale.setDescription(description);
        sale.setRefundAmount(quote.getRefundAmount());
        sale.setRefundPoints(quote.getRefundPoints());
        sale.setCreatedBy(shop.getCustomerId());
        sale.setCreatedAt(LocalDateTime.now(clock));
        return sale;
    }

    private AfterSaleItem line(AfterSale sale, RefundQuoteLineBO share) {
        var line = new AfterSaleItem();
        line.setId(ids.nextId());
        line.setAfterSaleId(sale.getId());
        line.setItemOrderId(share.getItemOrderId());
        line.setQuantity(share.getQuantity());
        line.setRefundAmount(share.getRefundAmount());
        line.setRefundPoints(share.getRefundPoints());
        line.setCreatedBy(sale.getCreatedBy());
        line.setCreatedAt(sale.getCreatedAt());
        return line;
    }

    private OrderOperateLog log(AfterSale sale) {
        var log = new OrderOperateLog();
        log.setId(ids.nextId());
        log.setOrderId(sale.getShopOrderId());
        log.setLevel(OrderLevel.SHOP);
        log.setOperateType("AFTER_SALE_APPLY");
        log.setOperatorType("CUSTOMER");
        log.setOperatorId(sale.getCreatedBy());
        log.setToContent("{\"afterSaleId\":\"%s\",\"status\":\"%s\"}".formatted(sale.getId(), sale.getStatus()));
        log.setCreatedBy(sale.getCreatedBy());
        log.setCreatedAt(sale.getCreatedAt());
        return log;
    }

    private static void requireOne(int count) {
        if (count != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
