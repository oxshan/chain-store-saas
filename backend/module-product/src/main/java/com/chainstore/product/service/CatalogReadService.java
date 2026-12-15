package com.chainstore.product.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.product.bo.SellableProductBO;
import com.chainstore.product.bo.SellableSkuBO;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 按门店和商户库存模式读取「实际售卖」的商品（PRD R3 / R4）：共享库存模式取总部商品，独立库存模式（含单店）取该门店副本。
 * 要求已在商户上下文里。
 */
public interface CatalogReadService {

    /** 在售商品，按 sort 升序、总部商品 ID 倒序。 */
    CursorPageResult<SellableProductBO> listOnSale(long storeId, Long categoryId, String cursor, int pageSize);

    /** 按总部商品 ID 取在售商品，顺序同入参（去重），最多 200 个；不在售 / 不存在的跳过。 */
    List<SellableProductBO> listOnSaleByHqIds(long storeId, List<Long> hqProductIds);

    /** 在售商品详情；不存在或不在售时为空。 */
    Optional<SellableProductBO> findOnSale(long storeId, long hqProductId);

    /** 把总部 SKU 解析成门店实际售卖的 SKU（不过滤上下架）；解析不到的不返回。 */
    List<SellableSkuBO> resolveSkus(Collection<Long> hqSkuIds, long storeId);
}
