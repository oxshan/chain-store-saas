package com.chainstore.marketing.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.marketing.dto.FullReductionPageReqDTO;
import com.chainstore.marketing.dto.FullReductionRspDTO;
import com.chainstore.marketing.dto.FullReductionSaveReqDTO;

public interface FullReductionService {

    PageResult<FullReductionRspDTO> page(FullReductionPageReqDTO query);

    FullReductionRspDTO get(long id);

    FullReductionRspDTO create(FullReductionSaveReqDTO req);

    FullReductionRspDTO update(long id, FullReductionSaveReqDTO req);

    FullReductionRspDTO stop(long id);
}
