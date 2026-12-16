package com.chainstore.order.mapper;

import com.chainstore.order.model.AfterSaleItem;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AfterSaleItemMapper {

    List<AfterSaleItem> selectHistoryForUpdate(@Param("shopId") long shopId);

    int insertForShop(@Param("line") AfterSaleItem line, @Param("shopId") long shopId,
                      @Param("locationId") long locationId);

    List<AfterSaleItem> selectByShop(@Param("shopId") long shopId, @Param("locationId") long locationId,
                                     @Param("customerId") long customerId);
}
