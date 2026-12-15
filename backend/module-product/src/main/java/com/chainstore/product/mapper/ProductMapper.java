package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.product.bo.CategoryCountBO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.model.Product;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 商品（总部商品 + 门店副本）。SQL 在 {@code resources/mapper/product/ProductMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface ProductMapper extends BaseMapper<Product> {

    /**
     * 总部商品分页（后台商品库）。排序由分页对象携带（白名单在 service 里转成列名）。
     *
     * @param keyword     标题包含，可为 null
     * @param categoryIds 分类（含子分类），null 表示不限
     * @param status      状态，可为 null
     */
    IPage<Product> selectHqPage(IPage<Product> page, @Param("keyword") String keyword,
            @Param("categoryIds") Collection<Long> categoryIds, @Param("status") ProductStatus status);

    /** 当前商户的总部商品数（含下架的，不含已删除的）。套餐限额只统计总部商品。 */
    long countHq();

    /** 按分类统计总部商品数。 */
    List<CategoryCountBO> countHqGroupByCategory();

    /** 某个分类下的总部商品数。 */
    long countHqByCategory(@Param("categoryId") long categoryId);

    /** 批量改总部商品的上下架；不是总部商品、不存在的 ID 不受影响。 */
    int updateHqStatus(@Param("ids") Collection<Long> ids, @Param("status") ProductStatus status);

    /**
     * 引用某运费模板的商品数，按总部商品计：总部商品本身和它的门店副本只算 1 个，
     * 副本还在引用而总部商品已改绑时也算这个总部商品。
     */
    long countHqUsingFreightTemplate(@Param("templateId") long templateId);

    /**
     * C 端在售商品（一页多取一条用于判断是否还有下一页）：本身上架、至少一个 ACTIVE 的 SKU；
     * 副本还要求总部商品上架。按 sort 升序、总部商品 ID 倒序。
     *
     * @param ownerType   HQ（共享库存）或 BRANCH（独立库存）
     * @param locationId  HQ 为 0；BRANCH 为门店
     * @param categoryIds 分类（含子分类），null 表示不限
     * @param cursor      上一页最后一条，null 表示第一页
     */
    List<Product> selectOnSalePage(@Param("ownerType") OwnerType ownerType, @Param("locationId") long locationId,
            @Param("categoryIds") Collection<Long> categoryIds, @Param("cursorSort") Integer cursorSort,
            @Param("cursorHqId") Long cursorHqId, @Param("limit") int limit);

    /**
     * 按总部商品 ID 取实际售卖的商品（不过滤上下架）：HQ 直接按 ID，BRANCH 按门店 + 来源商品。
     */
    /**
     * 某个门店的副本分页（门店商品），按 sort 升序、总部商品 ID 倒序。
     *
     * @param keyword 标题包含，可为 null
     */
    IPage<Product> selectBranchPage(IPage<Product> page, @Param("locationId") long locationId, @Param("keyword") String keyword);

    List<Product> selectByHqIds(@Param("ownerType") OwnerType ownerType, @Param("locationId") long locationId,
            @Param("hqProductIds") Collection<Long> hqProductIds);
}
