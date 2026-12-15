package com.chainstore.product.api;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.ProductDetail;
import java.util.List;
import java.util.Optional;

/**
 * C 端商品查询（F10 首页 / 列表 / 详情，F9 营销活动页）。按门店和商户库存模式取商品：
 * 独立库存模式（含单店商户）取该门店的副本，共享库存模式取总部商品（{@code storeId} 不影响结果）。
 *
 * <p>只返回<b>顾客能买</b>的商品：总部上架、副本上架（独立库存模式）、至少有一个 ACTIVE 的 SKU。
 * 要求已在商户上下文里（{@code MerchantContext}），C 端由调用方按 shopCode {@code callAs} 进入。
 * 只读，不要求调用方事务。不含库存，库存由调用方用 {@code StockApi} 补。
 */
public interface ProductQueryApi {

    /**
     * 门店在售商品列表，C 端无限滚动。
     *
     * @param storeId    顾客当前选择的门店
     * @param categoryId 只看某个分类（一级分类包含其下二级分类的商品）；{@code null} = 全部
     * @param cursor     上一页返回的 {@code nextCursor}；第一页传 {@code null}。游标格式由本模块决定，调用方原样透传
     * @param pageSize   每页条数，1–100（超出按 100）
     * @return 按商品排序值、再按总部商品 ID 倒序
     */
    CursorPageResult<ProductCard> listOnSale(long storeId, Long categoryId, String cursor, int pageSize);

    /**
     * 按总部商品 ID 取卡片：首页商品分组（{@code mall_home_config}）、营销活动的指定商品用。
     * 不在售的、不存在的、别的商户的、或该门店没有副本的 ID 直接跳过（不抛错）。
     *
     * @param storeId      顾客当前选择的门店
     * @param hqProductIds 总部商品 ID，最多 200 个；为空时返回空列表
     * @return 顺序同入参（去重后）
     */
    List<ProductCard> listByHqProductIds(long storeId, List<Long> hqProductIds);

    /**
     * 商品详情。
     *
     * @param storeId     顾客当前选择的门店
     * @param hqProductId 总部商品 ID
     * @return 商品不存在、属于别的商户、不在售、或该门店没有副本时为空；Controller 据此抛
     *         {@link ProductErrorCode#PRODUCT_NOT_FOUND}
     */
    Optional<ProductDetail> detail(long storeId, long hqProductId);

    /** 当前商户的分类树（一级按 sort 升序，各自带二级），C 端分类导航用。没有分类时为空列表。 */
    List<CategoryNode> categories();
}
