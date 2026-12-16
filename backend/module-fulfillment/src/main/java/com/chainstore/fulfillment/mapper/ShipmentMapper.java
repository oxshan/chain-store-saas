package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.model.Shipment;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 包裹 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface ShipmentMapper extends BaseMapper<Shipment> {

    Integer selectMaxPackageSeq(
            @Param("shopOrderId") Long shopOrderId,
            @Param("shipmentType") String shipmentType);

    List<Shipment> selectByShopOrderId(@Param("shopOrderId") Long shopOrderId);
}
