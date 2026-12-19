package com.chainstore.fulfillment.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.FreightApi.FreightQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightRequest;
import com.chainstore.fulfillment.dto.FreightPreviewReqDTO;
import com.chainstore.fulfillment.dto.FreightPreviewRspDTO;
import com.chainstore.fulfillment.dto.FreightTemplatePageReqDTO;
import com.chainstore.fulfillment.dto.FreightTemplateRspDTO;
import com.chainstore.fulfillment.dto.FreightTemplateSaveReqDTO;
import com.chainstore.fulfillment.dto.FreightTemplateSummaryRspDTO;

/** 运费模板的管理、试算与计算服务。 */
public interface FreightTemplateService {

    PageResult<FreightTemplateSummaryRspDTO> page(FreightTemplatePageReqDTO query);

    FreightTemplateRspDTO get(long id);

    FreightTemplateRspDTO create(FreightTemplateSaveReqDTO request);

    FreightTemplateRspDTO update(long id, FreightTemplateSaveReqDTO request);

    void delete(long id);

    FreightQuote calculate(FreightRequest request);

    FreightPreviewRspDTO preview(FreightPreviewReqDTO request);
}
