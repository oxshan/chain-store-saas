package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.model.LogisticsCompany;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/** 物流公司字典 Mapper（平台级表，在多租户忽略清单内）。 */
@Mapper
public interface LogisticsCompanyMapper extends BaseMapper<LogisticsCompany> {

    List<LogisticsCompany> selectEnabledOrdered();
}
