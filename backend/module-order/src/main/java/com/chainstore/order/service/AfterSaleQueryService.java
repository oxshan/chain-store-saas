package com.chainstore.order.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.PageResult;
import com.chainstore.order.dto.AfterSaleDetailRspDTO;
import com.chainstore.order.dto.AfterSaleSummaryRspDTO;
import com.chainstore.order.dto.MallAfterSaleCursorReqDTO;
import com.chainstore.order.dto.MerchantAfterSalePageReqDTO;

public interface AfterSaleQueryService {
    CursorPageResult<AfterSaleSummaryRspDTO> listMall(String shopCode, long customerId, MallAfterSaleCursorReqDTO query);

    AfterSaleDetailRspDTO mallDetail(String shopCode, long customerId, long id);

    PageResult<AfterSaleSummaryRspDTO> pageMerchant(MerchantAfterSalePageReqDTO query);

    AfterSaleDetailRspDTO merchantDetail(long id);
}
