package com.chainstore.order.mapper;

import com.chainstore.order.model.OrderOperateLog;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderOperateLogMapper {

    int insertPayLog(@Param("log") OrderOperateLog log);

    int insertShopLog(@Param("log") OrderOperateLog log, @Param("locationId") long locationId);

    int insertItemLog(@Param("log") OrderOperateLog log, @Param("locationId") long locationId);

    List<OrderOperateLog> selectPayLogs(@Param("orderId") long orderId);

    List<OrderOperateLog> selectShopLogs(@Param("orderId") long orderId, @Param("locationId") long locationId);

    List<OrderOperateLog> selectItemLogs(@Param("orderId") long orderId, @Param("locationId") long locationId);
}
