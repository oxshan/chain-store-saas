package com.chainstore.inventory.mapper;

import java.util.Collection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 库存预警汇总查询。SQL 在 {@code resources/mapper/inventory/StockAlertSummaryMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface StockAlertSummaryMapper {

    /** 统计当前商户（可选限定库存点）低库存预警 SKU 数量。 */
    long countWarningStocks(@Param("locationIds") Collection<Long> locationIds);
}
