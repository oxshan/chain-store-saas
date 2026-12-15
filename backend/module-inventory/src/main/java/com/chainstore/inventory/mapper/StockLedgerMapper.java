package com.chainstore.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.model.StockLedger;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 库存流水。SQL 在 {@code resources/mapper/inventory/StockLedgerMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface StockLedgerMapper extends BaseMapper<StockLedger> {

    /** 批量查询在 (biz_type, biz_no) 下已记账的 skuId（幂等跳过用）。 */
    List<Long> selectExistingSkuIdsByBiz(
            @Param("bizType") StockBizType bizType,
            @Param("bizNo") String bizNo,
            @Param("skuIds") Collection<Long> skuIds);

    /** 按 (biz_type, biz_no, sku_id) 当前读查询流水（并发幂等兜底用）。 */
    StockLedger selectByBizAndSkuForShare(
            @Param("bizType") StockBizType bizType,
            @Param("bizNo") String bizNo,
            @Param("skuId") long skuId);

    /** 库存流水分页查询。 */
    IPage<StockLedger> selectLedgerPage(
            IPage<StockLedger> page,
            @Param("locationId") Long locationId,
            @Param("locationIds") Collection<Long> locationIds,
            @Param("skuId") Long skuId,
            @Param("bizType") StockBizType bizType,
            @Param("bizNo") String bizNo,
            @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt);
}
