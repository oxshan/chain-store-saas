package com.chainstore.fulfillment.service;

import com.chainstore.fulfillment.dto.LogisticsCompanyRspDTO;
import java.util.List;

/** 物流公司字典查询服务。 */
public interface LogisticsCompanyService {

    List<LogisticsCompanyRspDTO> listEnabled();
}
