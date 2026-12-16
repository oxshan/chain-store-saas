package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.bo.ItemShippedQtyBO;
import com.chainstore.fulfillment.model.ShipmentItem;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 包裹商品明细 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface ShipmentItemMapper extends BaseMapper<ShipmentItem> {

    List<ShipmentItem> selectByShipmentIds(@Param("shipmentIds") List<Long> shipmentIds);

    List<ShipmentItem> selectByShipmentIdForUpdate(@Param("shipmentId") long shipmentId);

    List<ItemShippedQtyBO> sumShippedQtyByShopOrderId(
            @Param("shopOrderId") Long shopOrderId,
            @Param("shipmentType") String shipmentType);
}
