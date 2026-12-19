package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.convert.LogisticsCompanyConvert;
import com.chainstore.fulfillment.dto.LogisticsCompanyRspDTO;
import com.chainstore.fulfillment.mapper.LogisticsCompanyMapper;
import com.chainstore.fulfillment.service.LogisticsCompanyService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 物流公司字典查询服务实现。 */
@Service
@RequiredArgsConstructor
public class LogisticsCompanyServiceImpl implements LogisticsCompanyService {

    private final LogisticsCompanyMapper logisticsCompanyMapper;

    @Override
    public List<LogisticsCompanyRspDTO> listEnabled() {
        return LogisticsCompanyConvert.toRspList(logisticsCompanyMapper.selectEnabledOrdered());
    }
}
