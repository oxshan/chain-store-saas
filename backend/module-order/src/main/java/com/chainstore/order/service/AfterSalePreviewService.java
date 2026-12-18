package com.chainstore.order.service;

import com.chainstore.order.dto.AfterSalePreviewReqDTO;
import com.chainstore.order.dto.AfterSalePreviewRspDTO;

public interface AfterSalePreviewService {

    AfterSalePreviewRspDTO preview(String shopCode, long customerId, AfterSalePreviewReqDTO request);
}
