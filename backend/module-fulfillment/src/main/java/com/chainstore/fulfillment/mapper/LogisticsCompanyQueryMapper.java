package com.chainstore.fulfillment.mapper;

import com.chainstore.fulfillment.internal.logistics.LogisticsCompany;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 物流公司字典查询 Mapper（平台级表，无 merchant_id）。 */
@Mapper
public interface LogisticsCompanyQueryMapper {

    LogisticsCompany selectEnabledByCode(@Param("code") String code);

    LogisticsCompany selectByCode(@Param("code") String code);

    List<LogisticsCompany> selectByCodes(@Param("codes") Collection<String> codes);

    List<LogisticsCompany> selectByProviderCode(@Param("providerCode") String providerCode);
}
