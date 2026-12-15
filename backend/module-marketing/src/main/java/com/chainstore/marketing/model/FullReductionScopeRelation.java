package com.chainstore.marketing.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 满减活动适用范围关联（mkt_full_reduction_scope_relation）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_full_reduction_scope_relation")
public class FullReductionScopeRelation extends MerchantEntity {

    private Long activityId;
    private String scopeType;
    private Long targetId;
}
