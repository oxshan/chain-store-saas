package com.chainstore.marketing.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 优惠券适用范围关联（mkt_coupon_scope_relation）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_coupon_scope_relation")
public class CouponScopeRelation extends MerchantEntity {

    private Long templateId;
    private String scopeType;
    private Long targetId;
}
