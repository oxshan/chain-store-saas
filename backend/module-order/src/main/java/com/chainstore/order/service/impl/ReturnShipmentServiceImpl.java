package com.chainstore.order.service.impl;

import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_STATUS_CONFLICT;

import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentType;
import com.chainstore.fulfillment.api.dto.CreateReturnShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentItemCmd;
import com.chainstore.order.convert.ReturnShipmentConvert;
import com.chainstore.order.dto.ReturnShipmentReqDTO;
import com.chainstore.order.dto.ReturnShipmentRspDTO;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleItemMapper;
import com.chainstore.order.mapper.AfterSaleMapper;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.mapper.OrderOperateLogMapper;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.OrderAfterSaleService;
import com.chainstore.order.service.ReturnShipmentService;
import com.chainstore.platform.api.MerchantApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class ReturnShipmentServiceImpl implements ReturnShipmentService {

    private final MerchantApi merchants;
    private final OrderMapper orders;
    private final OrderAfterSaleService reviews;
    private final AfterSaleMapper sales;
    private final AfterSaleItemMapper lines;
    private final ShipmentApi shipments;
    private final OrderOperateLogMapper logs;
    private final SnowflakeIdGenerator ids;
    private final Clock clock;
    private final TransactionTemplate transactions;

    @Override
    public ReturnShipmentRspDTO register(String shopCode, long customerId, long afterSaleId, ReturnShipmentReqDTO request) {
        return MerchantContext.callAs(merchants.requireOpenShop(shopCode).id(), () -> {
            Long shopId = sales.findVisibleShopId(afterSaleId, customerId);
            if (shopId == null) {
                throw new BizException(ORDER_NOT_FOUND);
            }
            return transactions.execute(transaction -> registerLocked(shopId, customerId, afterSaleId, request));
        });
    }

    private ReturnShipmentRspDTO registerLocked(long shopId, long customerId, long id, ReturnShipmentReqDTO request) {
        Order shop = orders.selectShopOrderByIdForUpdate(shopId);
        if (shop == null || shop.getCustomerId() != customerId || !Boolean.TRUE.equals(shop.getVisible())) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        long locationId = shop.getLocationId();
        reviews.lockAndReview(shopId, locationId, customerId);
        AfterSale sale = sales.selectForUpdate(id, shopId, locationId);
        if (sale == null) {
            throw new BizException(ORDER_NOT_FOUND);
        }
        String code = request.getCompanyCode().trim();
        String waybill = request.getWaybillNo().trim();
        List<ShipmentItemCmd> items = lines.selectHistoryForUpdate(shopId).stream()
                .filter(line -> line.getAfterSaleId() == id)
                .map(line -> new ShipmentItemCmd(line.getItemOrderId(), line.getQuantity())).toList();
        if (items.isEmpty()) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        CreateReturnShipmentCmd command = new CreateReturnShipmentCmd(shopId, id, code, waybill, customerId, items);
        if (sale.getStatus() == AfterSaleStatus.PENDING_RECEIVE) {
            ShipmentDTO saved = shipments.findReturnShipment(shopId, id)
                    .orElseThrow(() -> new BizException(ORDER_STATUS_CONFLICT));
            return replay(sale, command, saved);
        }
        AfterSaleTransition.advance(sale.getType(), sale.getStatus(), AfterSaleEvent.RETURN_SHIPMENT);
        LocalDateTime now = LocalDateTime.now(clock);
        if (sales.registerReturn(sale, code, waybill, now, customerId) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        ShipmentDTO shipment = shipments.createReturnShipment(command);
        if (logs.insertShopLog(ReturnShipmentConvert.log(sale, ids.nextId(), customerId, now), locationId) != 1) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        return ReturnShipmentConvert.response(shipment);
    }

    static ReturnShipmentRspDTO replay(AfterSale sale, CreateReturnShipmentCmd command, ShipmentDTO saved) {
        var savedItems = saved.getItems().stream()
                .map(item -> new ShipmentItemCmd(item.getItemOrderId(), item.getQuantity())).toList();
        if (sale.getType() != AfterSaleType.RETURN_REFUND
                || !command.getCompanyCode().equalsIgnoreCase(sale.getReturnCompanyCode())
                || !command.getWaybillNo().equals(sale.getReturnWaybillNo())
                || saved.getShipmentType() != ShipmentType.RETURN
                || !command.getShopOrderId().equals(saved.getShopOrderId())
                || !command.getAfterSaleId().equals(saved.getAfterSaleId())
                || !command.getShippedBy().equals(saved.getShippedBy())
                || !command.getCompanyCode().equalsIgnoreCase(saved.getCompanyCode())
                || !command.getWaybillNo().equals(saved.getWaybillNo())
                || savedItems.size() != command.getItems().size()
                || !new HashSet<>(savedItems).containsAll(command.getItems())) {
            throw new BizException(ORDER_STATUS_CONFLICT);
        }
        return ReturnShipmentConvert.response(saved);
    }
}
