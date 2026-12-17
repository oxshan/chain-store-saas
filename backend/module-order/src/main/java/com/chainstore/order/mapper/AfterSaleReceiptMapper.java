package com.chainstore.order.mapper;

import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.model.AfterSale;
import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AfterSaleReceiptMapper {
    Order findShop(@Param("id") long id);

    AfterSaleRowBO lockSale(@Param("id") long id, @Param("shop") Order shop);

    int confirm(@Param("sale") AfterSale sale, @Param("staffId") long staffId, @Param("now") LocalDateTime now);

    int audit(@Param("sale") AfterSale sale, @Param("staffId") long staffId,
              @Param("now") LocalDateTime now, @Param("logId") long logId);
}
