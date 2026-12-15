package com.chainstore.product.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.product.dto.HqProductListRspDTO;
import com.chainstore.product.dto.HqProductPageReqDTO;
import com.chainstore.product.dto.HqProductRspDTO;
import com.chainstore.product.dto.HqProductSaveReqDTO;
import com.chainstore.product.dto.HqProductStatusReqDTO;
import com.chainstore.product.dto.HqProductStatusRspDTO;

/** 总部商品库（老板 / 管理员）。 */
public interface HqProductService {

    PageResult<HqProductListRspDTO> page(HqProductPageReqDTO req);

    HqProductRspDTO get(long id);

    HqProductRspDTO create(HqProductSaveReqDTO req);

    HqProductRspDTO update(long id, HqProductSaveReqDTO req);

    HqProductStatusRspDTO updateStatus(HqProductStatusReqDTO req);
}
