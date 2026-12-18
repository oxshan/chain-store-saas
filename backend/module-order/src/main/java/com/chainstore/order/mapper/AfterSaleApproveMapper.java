package com.chainstore.order.mapper;

import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AfterSaleApproveMapper {
    Order findShop(@Param("id") long id);

    int approve(@Param("sale") AfterSale sale, @Param("staffId") long staffId, @Param("now") LocalDateTime now);
}
