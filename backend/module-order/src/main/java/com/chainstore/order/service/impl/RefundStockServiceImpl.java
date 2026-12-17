package com.chainstore.order.service.impl;

import static com.chainstore.inventory.api.dto.StockBizType.REFUND_RETURN;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.order.bo.AfterSaleReviewBO;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.RefundStockService;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefundStockServiceImpl implements RefundStockService {

    private final OrderAfterSaleService afterSales;
    private final OrderMapper orders;
    private final AfterSaleMapper sales;
    private final AfterSaleItemMapper lines;
    private final StockApi stocks;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void restore(long shopId, long locationId, long customerId, long afterSaleId) {
        Long merchant = MerchantContext.require();
        var review = afterSales.lockAndReview(shopId, locationId, customerId);
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || !merchant.equals(shop.getMerchantId()) || !Long.valueOf(locationId).equals(shop.getLocationId())
                || shop.getCustomerId() != customerId || locationId <= 0) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(review.getShop().reverseStatus(shop.getQuantity()).equals(shop.getReverseStatus()));
        var items = synchronizedItems(shop, review);
        var sale = sales.selectForUpdate(afterSaleId, shopId, locationId);
        if (sale == null || !merchant.equals(sale.getMerchantId()) || !shop.getId().equals(sale.getShopOrderId())
                || !shop.getLocationId().equals(sale.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        require(sale.getStatus() == AfterSaleStatus.REFUNDED && sale.getRefundedAt() != null
                && sale.getType() != null && sale.getAfterSaleNo() != null && !sale.getAfterSaleNo().isBlank());

        Map<Long, Integer> quantities = new TreeMap<>();
        for (var line : lines.selectHistoryForUpdate(shopId)) {
            if (line.getAfterSaleId() != afterSaleId) {
                continue;
            }
            Order item = items.remove(line.getItemOrderId());
            require(merchant.equals(line.getMerchantId()) && item != null && item.getSkuId() != null
                    && item.getSkuId() > 0 && line.getQuantity() > 0 && line.getQuantity() <= item.getRefundedQuantity());
            quantities.merge(item.getSkuId(), line.getQuantity(), Math::addExact);
        }
        require(!quantities.isEmpty());
        var changes = quantities.entrySet().stream().map(entry -> new StockLine(entry.getKey(), entry.getValue())).toList();
        stocks.restore(shop.getLocationId(), changes, REFUND_RETURN, sale.getAfterSaleNo());
    }

    private Map<Long, Order> synchronizedItems(Order shop, AfterSaleReviewBO review) {
        Map<Long, Order> items = new HashMap<>();
        for (Order item : orders.selectItemsByShopIdForUpdate(shop.getId(), shop.getLocationId())) {
            var progress = review.getItems().get(item.getId());
            require(progress != null && progress.getRefundedQuantity() == item.getRefundedQuantity()
                    && progress.getRefundedAmount() == item.getRefundedAmount()
                    && progress.reverseStatus(item.getQuantity()).equals(item.getReverseStatus()));
            items.put(item.getId(), item);
        }
        require(items.keySet().equals(review.getItems().keySet()));
        return items;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
    }
}
