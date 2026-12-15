package com.chainstore.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.inventory.model.SkuStock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 库存点 SKU 库存。SQL 在 {@code resources/mapper/inventory/SkuStockMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface SkuStockMapper extends BaseMapper<SkuStock> {

    SkuStock selectByLocationAndSku(@Param("locationId") long locationId, @Param("skuId") long skuId);

    /** 当前读（FOR SHARE）：并发更新失败或插入冲突后读取最新已提交余额。 */
    SkuStock selectByLocationAndSkuForShare(@Param("locationId") long locationId, @Param("skuId") long skuId);

    List<SkuStock> selectByLocationAndSkuIds(@Param("locationId") long locationId, @Param("skuIds") Collection<Long> skuIds);

    /** 条件扣减可售库存（防止超卖）：WHERE available >= quantity。 */
    int deductAvailable(
            @Param("locationId") long locationId,
            @Param("skuId") long skuId,
            @Param("quantity") int quantity,
            @Param("now") LocalDateTime now,
            @Param("operatorId") Long operatorId);

    /** 原子累加可售库存。 */
    int addAvailable(
            @Param("locationId") long locationId,
            @Param("skuId") long skuId,
            @Param("quantity") int quantity,
            @Param("now") LocalDateTime now,
            @Param("operatorId") Long operatorId);

    /** 原子累加可售库存并同时更新预警值（批量录入初始库存用）。 */
    int addAvailableAndWarnThreshold(
            @Param("locationId") long locationId,
            @Param("skuId") long skuId,
            @Param("quantity") int quantity,
            @Param("warnThreshold") int warnThreshold,
            @Param("now") LocalDateTime now,
            @Param("operatorId") Long operatorId);

    /** 更新预警值。 */
    int updateWarnThreshold(
            @Param("locationId") long locationId,
            @Param("skuId") long skuId,
            @Param("warnThreshold") int warnThreshold,
            @Param("now") LocalDateTime now,
            @Param("operatorId") Long operatorId);

    /** 库存分页查询。 */
    IPage<SkuStock> selectStockPage(
            IPage<SkuStock> page,
            @Param("locationId") Long locationId,
            @Param("locationIds") Collection<Long> locationIds,
            @Param("skuId") Long skuId,
            @Param("lowStockOnly") Boolean lowStockOnly);
}
