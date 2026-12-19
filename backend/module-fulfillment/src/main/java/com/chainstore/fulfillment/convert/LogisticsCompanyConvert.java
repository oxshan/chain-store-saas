package com.chainstore.fulfillment.convert;

import com.chainstore.fulfillment.dto.LogisticsCompanyRspDTO;
import com.chainstore.fulfillment.model.LogisticsCompany;
import java.util.List;

/** 物流公司实体到响应 DTO 的转换器。 */
public final class LogisticsCompanyConvert {

    private LogisticsCompanyConvert() {
    }

    public static LogisticsCompanyRspDTO toRsp(LogisticsCompany company) {
        if (company == null) {
            return null;
        }
        return LogisticsCompanyRspDTO.builder()
                .code(company.getCode())
                .name(company.getName())
                .providerCode(company.getProviderCode())
                .build();
    }

    public static List<LogisticsCompanyRspDTO> toRspList(List<LogisticsCompany> companies) {
        if (companies == null || companies.isEmpty()) {
            return List.of();
        }
        return companies.stream().map(LogisticsCompanyConvert::toRsp).toList();
    }
}
