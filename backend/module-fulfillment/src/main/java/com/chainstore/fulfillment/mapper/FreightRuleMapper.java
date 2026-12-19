package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.model.FreightRule;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 运费规则 Mapper（商户业务表，多租户插件自动注入 merchant_id）。 */
@Mapper
public interface FreightRuleMapper extends BaseMapper<FreightRule> {

    List<FreightRule> selectByTemplateIds(@Param("templateIds") Collection<Long> templateIds);

    int softDeleteByTemplateId(
            @Param("templateId") long templateId,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);
}
