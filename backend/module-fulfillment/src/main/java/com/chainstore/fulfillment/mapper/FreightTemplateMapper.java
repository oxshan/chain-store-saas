package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.fulfillment.api.FreightChargeType;
import com.chainstore.fulfillment.model.FreightTemplate;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 运费模板 Mapper（商户业务表，多租户插件自动注入 merchant_id）。 */
@Mapper
public interface FreightTemplateMapper extends BaseMapper<FreightTemplate> {

    IPage<FreightTemplate> selectTemplatePage(Page<FreightTemplate> page);

    int updateTemplate(
            @Param("id") long id,
            @Param("name") String name,
            @Param("chargeType") FreightChargeType chargeType,
            @Param("freeThresholdAmount") Long freeThresholdAmount,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);
}
