package com.chainstore.order.mapper;

import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AfterSaleRejectMapper {
    Order findShop(@Param("id") long id);

    int reject(@Param("sale") AfterSale sale, @Param("staffId") long staffId,
               @Param("reason") String reason, @Param("now") LocalDateTime now);
}
