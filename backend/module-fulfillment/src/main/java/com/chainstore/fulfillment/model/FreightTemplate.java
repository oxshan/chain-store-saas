package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.fulfillment.api.FreightChargeType;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 运费模板（商户业务表）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ful_freight_template")
public class FreightTemplate extends MerchantEntity {

    private String name;
    private FreightChargeType chargeType;
    private Long freeThresholdAmount;
    @TableLogic
    private Boolean deleted;
}
