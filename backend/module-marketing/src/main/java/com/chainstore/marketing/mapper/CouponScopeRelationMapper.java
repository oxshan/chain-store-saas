package com.chainstore.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.marketing.model.CouponScopeRelation;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CouponScopeRelationMapper extends BaseMapper<CouponScopeRelation> {

    List<CouponScopeRelation> selectByTemplateId(@Param("templateId") long templateId);

    List<CouponScopeRelation> selectByTemplateIds(@Param("templateIds") Collection<Long> templateIds);

    int deleteByTemplateId(@Param("templateId") long templateId);
}
