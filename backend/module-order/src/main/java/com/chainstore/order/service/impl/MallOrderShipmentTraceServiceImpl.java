package com.chainstore.order.service.impl;

import static com.chainstore.fulfillment.api.FulfillmentErrorCode.SHIPMENT_NOT_FOUND;
import static com.chainstore.order.api.OrderErrorCode.ORDER_NOT_FOUND;

import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentTraceApi;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.mapper.OrderMapper;
import com.chainstore.order.model.Order;
import com.chainstore.order.service.MallOrderShipmentTraceService;
import com.chainstore.platform.api.MerchantApi;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** C 端顾客订单包裹物流轨迹查询服务实现。 */
@Service
@RequiredArgsConstructor
public class MallOrderShipmentTraceServiceImpl implements MallOrderShipmentTraceService {

    private final MerchantApi merchantApi;
    private final OrderMapper orderMapper;
    private final ShipmentApi shipmentApi;
    private final ShipmentTraceApi shipmentTraceApi;

    @Override
    public ShipmentTraceSummaryDTO getTraces(
            String shopCode, long shopOrderId, long shipmentId, long customerId, boolean refresh) {
        long merchantId = merchantApi.requireOpenShop(shopCode).id();
        return MerchantContext.callAs(merchantId, () -> {
            Order shop = orderMapper.selectShopOrderByIdOnly(shopOrderId);
            if (shop == null
                    || !Objects.equals(shop.getCustomerId(), customerId)
                    || !Boolean.TRUE.equals(shop.getVisible())) {
                throw new BizException(ORDER_NOT_FOUND);
            }

            List<ShipmentDTO> shipments = shipmentApi.listByShopOrderId(shop.getId());
            boolean ownsShipment = shipments.stream()
                    .anyMatch(shipment -> Objects.equals(shipment.getId(), shipmentId));
            if (!ownsShipment) {
                throw new BizException(SHIPMENT_NOT_FOUND);
            }

            return refresh
                    ? shipmentTraceApi.refreshAndListTraces(shipmentId)
                    : shipmentTraceApi.getTracesByShipmentId(shipmentId);
        });
    }
}
