package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.order.bo.AfterSaleReceiptBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleQueryMapper;
import com.chainstore.order.mapper.AfterSaleReceiptMapper;
import com.chainstore.order.service.AfterSaleReceiptService;
import com.chainstore.order.service.OrderAfterSaleService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class AfterSaleReceiptServiceImpl implements AfterSaleReceiptService {
    private final AfterSaleReceiptMapper receipts;
    private final OrderAfterSaleService reviews;
    private final AfterSaleQueryMapper queries;
    private final ShipmentApi shipments;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public AfterSaleReceiptBO confirmReceipt(long afterSaleId) {
        MerchantContext.require();
        var staff = StaffContext.require();
        if (!staff.hasPermission("after-sale:manage")) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                        Isolation.READ_COMMITTED.value())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        var shop = receipts.findShop(afterSaleId);
        if (shop == null || !staff.canAccessLocation(shop.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        reviews.lockAndReview(shop.getId(), shop.getLocationId(), shop.getCustomerId());
        var sale = receipts.lockSale(afterSaleId, shop);
        if (sale == null || !staff.canAccessLocation(sale.getLocationId())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        boolean first = firstReceipt(sale);
        verifyShipment(sale, shop.getCustomerId());
        if (first) {
            recordReceipt(sale, staff.staffId());
        }
        return new AfterSaleReceiptBO(shop.getPayOrderId(), sale.getId(), sale.getRefundAmount(), first);
    }

    static boolean firstReceipt(AfterSaleRowBO sale) {
        if (sale.getReviewedBy() == null || sale.getReviewedAt() == null || sale.getRejectReason() != null
                || sale.getRefundedAt() != null || !StringUtils.hasText(sale.getReturnCompanyCode())
                || !StringUtils.hasText(sale.getReturnWaybillNo())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        if (sale.getType() == AfterSaleType.RETURN_REFUND && sale.getStatus() == AfterSaleStatus.REFUNDING) {
            return false;
        }
        return AfterSaleTransition.advance(sale.getType(), sale.getStatus(), AfterSaleEvent.CONFIRM_RECEIPT)
                .initiateRefund();
    }

    private void verifyShipment(AfterSaleRowBO sale, long customerId) {
        var shipment = shipments.findReturnShipment(sale.getShopOrderId(), sale.getId())
                .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
        if (!Long.valueOf(customerId).equals(shipment.getShippedBy())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        var lines = queries.lines(List.of(sale.getId()));
        AfterSaleQueryChecks.freight(sale, lines);
        AfterSaleQueryChecks.shipment(sale, lines, shipment);
    }

    private void recordReceipt(AfterSaleRowBO sale, long staffId) {
        var now = LocalDateTime.now(clock);
        if (receipts.confirm(sale, staffId, now) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        try {
            if (receipts.audit(sale, staffId, now, ids.nextId()) != 1) {
                throw new BizException(ORDER_STATUS_CONFLICT);
            }
        } catch (DuplicateKeyException duplicate) {
            throw BizException.withCause(ORDER_STATUS_CONFLICT, duplicate);
        }
    }
}
