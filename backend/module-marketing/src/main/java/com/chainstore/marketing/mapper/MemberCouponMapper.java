package com.chainstore.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.marketing.model.MemberCoupon;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberCouponMapper extends BaseMapper<MemberCoupon> {

    int countByTemplateAndCustomer(@Param("templateId") long templateId, @Param("customerId") long customerId);

    List<MemberCoupon> selectByCustomerAndTemplateIds(
            @Param("customerId") long customerId,
            @Param("templateIds") Collection<Long> templateIds);

    List<MemberCoupon> selectUnusedValidByCustomer(
            @Param("customerId") long customerId,
            @Param("now") LocalDateTime now);

    List<MemberCoupon> selectMyCouponsByTab(
            @Param("customerId") long customerId,
            @Param("tab") String tab,
            @Param("now") LocalDateTime now,
            @Param("cursorId") Long cursorId,
            @Param("limit") int limit);

    MemberCoupon selectByIdForUpdate(@Param("id") long id);

    int lockCoupon(
            @Param("id") long id,
            @Param("customerId") long customerId,
            @Param("shopOrderId") long shopOrderId,
            @Param("now") LocalDateTime now);

    int useCoupon(
            @Param("id") long id,
            @Param("shopOrderId") long shopOrderId,
            @Param("now") LocalDateTime now);

    int releaseCoupon(
            @Param("id") long id,
            @Param("shopOrderId") long shopOrderId,
            @Param("targetStatus") String targetStatus,
            @Param("now") LocalDateTime now);

    int returnUsedCoupon(
            @Param("id") long id,
            @Param("shopOrderId") long shopOrderId,
            @Param("targetStatus") String targetStatus,
            @Param("now") LocalDateTime now);
}
