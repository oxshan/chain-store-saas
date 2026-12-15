package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.product.bo.RelationCountBO;
import com.chainstore.product.model.ProductRelation;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 总部商品 ↔ 门店副本。SQL 在 {@code resources/mapper/product/ProductRelationMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface ProductRelationMapper extends BaseMapper<ProductRelation> {

    ProductRelation selectByHqAndLocation(@Param("hqProductId") long hqProductId, @Param("locationId") long locationId);

    /** 同上并锁行（事务内）：同一副本的同步串行化。 */
    ProductRelation selectByHqAndLocationForUpdate(@Param("hqProductId") long hqProductId, @Param("locationId") long locationId);

    ProductRelation selectByBranchProductId(@Param("branchProductId") long branchProductId);

    List<ProductRelation> selectByHqProductIds(@Param("hqProductIds") Collection<Long> hqProductIds);

    /** 某些总部商品在某些门店的关系。 */
    List<ProductRelation> selectByHqAndLocations(@Param("hqProductIds") Collection<Long> hqProductIds,
            @Param("locationIds") Collection<Long> locationIds);

    /** 有门店改过字段的关系。 */
    List<ProductRelation> selectOverridden();

    /** 按总部商品汇总：已下发门店数、待同步数、失败数。 */
    List<RelationCountBO> countByHqProduct(@Param("hqProductIds") Collection<Long> hqProductIds);

    /** 按门店汇总已下发的商品数。 */
    List<RelationCountBO> countByLocation();

    /** 把关系标为待同步（总部更新后）。 */
    int markPending(@Param("ids") Collection<Long> ids);
}
