package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.model.Sku;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** SKU。SQL 在 {@code resources/mapper/product/SkuMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface SkuMapper extends BaseMapper<Sku> {

    /** 这些商品的全部 SKU（含停用的），按 ID 升序（即设置顺序）。 */
    List<Sku> selectByProductIds(@Param("productIds") Collection<Long> productIds);

    /**
     * 按总部 SKU ID 取实际售卖的 SKU（不过滤状态）：HQ 直接按 ID，BRANCH 按门店 + 来源 SKU。
     */
    List<Sku> selectByHqSkuIds(@Param("ownerType") OwnerType ownerType, @Param("locationId") long locationId,
            @Param("hqSkuIds") Collection<Long> hqSkuIds);
}
