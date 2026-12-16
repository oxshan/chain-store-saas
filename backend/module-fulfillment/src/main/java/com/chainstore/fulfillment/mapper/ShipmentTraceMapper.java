package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.model.ShipmentTrace;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 物流轨迹 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface ShipmentTraceMapper extends BaseMapper<ShipmentTrace> {

    List<ShipmentTrace> selectByShipmentId(@Param("shipmentId") Long shipmentId);

    List<String> selectExistingHashes(
            @Param("shipmentId") Long shipmentId,
            @Param("hashes") Collection<String> hashes);
}
