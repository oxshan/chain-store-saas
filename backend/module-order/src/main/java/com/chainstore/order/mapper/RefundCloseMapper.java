package com.chainstore.order.mapper;

import com.chainstore.order.model.Order;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefundCloseMapper {

    List<Order> lockItems(@Param("shopId") long shopId);

    int close(@Param("order") Order order, @Param("now") LocalDateTime now);
}
