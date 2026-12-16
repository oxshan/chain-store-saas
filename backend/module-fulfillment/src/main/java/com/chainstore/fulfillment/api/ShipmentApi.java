package com.chainstore.fulfillment.api;

import com.chainstore.fulfillment.api.dto.CreateDeliveryShipmentCmd;
import com.chainstore.fulfillment.api.dto.ShipmentDTO;
import java.util.List;
import java.util.Map;

/**
 * 包裹与分包发货跨模块契约（{@code ful_shipment}、{@code ful_shipment_item}）。
 *
 * <p>所有方法要求调用方已在商户上下文（{@code MerchantContext}）内执行。
 */
public interface ShipmentApi {

    /**
     * 创建发货包裹（{@code shipment_type = DELIVERY}）并保存包裹明细。
     *
     * <p><b>必须在调用方事务内调用</b>（实现声明 {@code Propagation.MANDATORY}），加入订单发货事务。
     * 校验物流公司启用、明细非空且数量大于 0，自动递增 {@code package_seq}。
     */
    ShipmentDTO createDeliveryShipment(CreateDeliveryShipmentCmd cmd);

    /** 按 {@code package_seq} 升序查询店铺单下的全部包裹及其明细。 */
    List<ShipmentDTO> listByShopOrderId(long shopOrderId);

    /** 聚合店铺单下每个 {@code item_order_id} 的累计已发货数量（仅统计 {@code DELIVERY} 包裹），供防超发校验。 */
    Map<Long, Integer> sumShippedQtyByShopOrderId(long shopOrderId);
}
