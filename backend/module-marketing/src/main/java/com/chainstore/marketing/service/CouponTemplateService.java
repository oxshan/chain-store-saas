package com.chainstore.marketing.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.marketing.dto.CouponTemplatePageReqDTO;
import com.chainstore.marketing.dto.CouponTemplateRspDTO;
import com.chainstore.marketing.dto.CouponTemplateSaveReqDTO;

public interface CouponTemplateService {

    PageResult<CouponTemplateRspDTO> page(CouponTemplatePageReqDTO query);

    CouponTemplateRspDTO get(long id);

    CouponTemplateRspDTO create(CouponTemplateSaveReqDTO req);

    CouponTemplateRspDTO update(long id, CouponTemplateSaveReqDTO req);

    CouponTemplateRspDTO stop(long id);
}
