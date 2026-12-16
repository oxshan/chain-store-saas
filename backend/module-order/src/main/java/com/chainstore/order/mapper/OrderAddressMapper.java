package com.chainstore.order.mapper;

import com.chainstore.order.model.OrderAddress;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderAddressMapper {

    int insertShopAddress(@Param("address") OrderAddress address, @Param("locationId") long locationId);

    List<OrderAddress> selectShopAddresses(@Param("shopId") long shopId, @Param("locationId") long locationId);
}
