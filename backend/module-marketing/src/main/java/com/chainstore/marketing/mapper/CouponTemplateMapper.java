package com.chainstore.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.marketing.model.CouponTemplate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CouponTemplateMapper extends BaseMapper<CouponTemplate> {

    IPage<CouponTemplate> selectTemplatePage(
            IPage<CouponTemplate> page,
            @Param("status") String status,
            @Param("type") String type,
            @Param("keyword") String keyword);

    CouponTemplate selectByIdForUpdate(@Param("id") long id);

    int incrementIssuedQty(@Param("id") long id, @Param("now") LocalDateTime now);

    int updateStatusToStopped(@Param("id") long id, @Param("now") LocalDateTime now);

    List<CouponTemplate> selectClaimable(@Param("now") LocalDateTime now);

    List<CouponTemplate> selectByIdList(@Param("ids") Collection<Long> ids);
}
