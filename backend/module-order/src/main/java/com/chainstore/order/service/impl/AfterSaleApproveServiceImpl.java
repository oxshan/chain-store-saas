package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.StaffContext;
import com.chainstore.order.convert.AfterSaleApproveConvert;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.mapper.AfterSaleApproveMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.AfterSaleApproveService;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AfterSaleApproveServiceImpl implements AfterSaleApproveService {
    private final AfterSaleApproveMapper approvals;
    private final OrderAfterSaleService reviews;
    private final AfterSaleMapper sales;
    private final OrderOperateLogMapper logs;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void approve(long id, String returnAddress) {
        var staff = StaffContext.require();
        Order shop = approvals.findShop(id);
        if (shop == null || !staff.canAccessLocation(shop.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        long shopId = shop.getId();
        long locationId = shop.getLocationId();
        long customerId = shop.getCustomerId();
        reviews.lockAndReview(shopId, locationId, customerId);
        AfterSale sale = sales.selectForUpdate(id, shopId, locationId);
        if (sale == null || !staff.canAccessLocation(sale.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        AfterSaleTransition.advance(sale.getType(), sale.getStatus(), AfterSaleEvent.APPROVE);
        LocalDateTime now = LocalDateTime.now(clock);
        if (approvals.approve(sale, staff.staffId(), now) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        reviews.synchronize(shopId, locationId, customerId);
        String address = returnAddress == null ? "" : returnAddress.strip();
        var log = AfterSaleApproveConvert.log(sale, address, ids.nextId(), staff.staffId(), now);
        try {
            if (logs.insertShopLog(log, locationId) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        } catch (DuplicateKeyException duplicate) {
            throw BizException.withCause(ORDER_STATUS_CONFLICT, duplicate);
        }
    }
}
