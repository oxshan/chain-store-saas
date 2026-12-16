package com.chainstore.order.mapper;

import com.chainstore.order.model.AfterSale;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AfterSaleMapper {

    Long findVisibleShopId(@Param("id") long id, @Param("customerId") long customerId);

    int registerReturn(@Param("sale") AfterSale sale, @Param("companyCode") String companyCode,
                       @Param("waybillNo") String waybillNo, @Param("now") LocalDateTime now,
                       @Param("customerId") long customerId);

    List<AfterSale> selectHistoryForUpdate(@Param("shopId") long shopId);

    int insertForShop(@Param("sale") AfterSale sale, @Param("customerId") long customerId);

    List<AfterSale> selectByShop(@Param("shopId") long shopId, @Param("locationId") long locationId,
                                 @Param("customerId") long customerId);

    AfterSale selectForUpdate(@Param("id") long id, @Param("shopId") long shopId,
                              @Param("locationId") long locationId);

    int markRefunded(@Param("id") long id, @Param("shopId") long shopId, @Param("locationId") long locationId,
                     @Param("refundedAt") LocalDateTime refundedAt, @Param("updatedBy") Long updatedBy);
}
