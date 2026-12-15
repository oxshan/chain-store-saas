package com.chainstore.product.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.product.dto.MallCategoryRspDTO;
import com.chainstore.product.dto.MallProductCardRspDTO;
import com.chainstore.product.dto.MallProductDetailRspDTO;
import java.util.List;

/** C 端商品浏览：按路径里的 shopCode 进入商户上下文，再按门店取商品。 */
public interface MallProductService {

    List<MallCategoryRspDTO> categories(String shopCode);

    CursorPageResult<MallProductCardRspDTO> list(String shopCode, long locationId, Long categoryId, String cursor, int pageSize);

    /** @throws com.chainstore.common.error.BizException 商品不存在或不在售（{@code PRODUCT_NOT_FOUND}） */
    MallProductDetailRspDTO detail(String shopCode, long locationId, long hqProductId);
}
