package com.chainstore.order.mapper;

import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.model.Order;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderMapper {

    int insertPayOrder(Order order);

    int insertShopOrder(Order order);

    int insertItemOrder(Order order);

    Order selectPayOrderById(@Param("id") long id);

    Order selectPayOrderByIdForUpdate(@Param("id") long id);

    Order selectShopOrderById(@Param("id") long id, @Param("locationId") long locationId);

    Order selectItemOrderById(@Param("id") long id, @Param("locationId") long locationId);

    List<Order> selectShopOrdersByPayId(@Param("payId") long payId);

    List<Order> selectItemsByShopId(@Param("shopId") long shopId, @Param("locationId") long locationId);

    int updatePayStatus(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateShopStatus(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateItemStatus(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);
}
