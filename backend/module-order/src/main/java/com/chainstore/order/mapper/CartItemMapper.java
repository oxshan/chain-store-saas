package com.chainstore.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.order.model.CartItem;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CartItemMapper extends BaseMapper<CartItem> {

    List<CartItem> listByCustomer(@Param("customerId") long customerId);

    List<CartItem> lockSelectedItems(@Param("customerId") long customerId, @Param("ids") List<Long> ids);

    void addOrIncrement(CartItem item);

    int updateItem(@Param("customerId") long customerId, @Param("id") long id,
            @Param("qty") Integer qty, @Param("selected") Boolean selected, @Param("now") LocalDateTime now);

    int selectItems(@Param("customerId") long customerId, @Param("ids") List<Long> ids,
            @Param("selected") boolean selected, @Param("now") LocalDateTime now);

    int deleteItems(@Param("customerId") long customerId, @Param("ids") List<Long> ids);
}
